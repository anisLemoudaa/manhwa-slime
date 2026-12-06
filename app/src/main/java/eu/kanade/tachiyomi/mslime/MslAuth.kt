package eu.kanade.tachiyomi.mslime

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.widget.Toast
import eu.kanade.tachiyomi.ui.main.MainActivity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

object MslAuth {
    private const val BASE = "https://fqzdvcjekjgpdvomobre.supabase.co"
    private const val KEY = "sb_publishable_NpIFxgCHhuVs3yYqm8ynIA__DQ2A0xs"
    private const val REDIRECT = "manhwaslime://auth"

    private fun sp(ctx: Context) = ctx.getSharedPreferences("msl_auth", Context.MODE_PRIVATE)

    fun email(ctx: Context): String = sp(ctx).getString("email", "") ?: ""

    fun signOut(ctx: Context) {
        MslChatRealtime.reset()
        sp(ctx).edit().clear().apply()
    }

    private fun payload(token: String): JSONObject? {
        return try {
            val part = token.split(".")[1]
            JSONObject(String(Base64.decode(part, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)))
        } catch (e: Exception) {
            null
        }
    }

    private fun friendlyAuthError(raw: String): String {
        val normalized = raw.lowercase()
        return when {
            normalized.contains("identity is already linked to another user") ||
                normalized.contains("identity_already_exists") ->
                "حساب Google هذا مرتبط بالفعل بحسابك السابق. اختر «تسجيل الدخول بحساب موجود» بدلاً من «ربط حساب ضيف». لم يتم دمج الحسابات أو نقل بياناتها."
            normalized.contains("access_denied") || normalized.contains("user_cancelled") ->
                "تم إلغاء تسجيل الدخول. يمكنك المحاولة مرة أخرى."
            normalized.contains("network") || normalized.contains("timeout") ->
                "تعذّر الاتصال أثناء تسجيل الدخول. تحقق من الإنترنت ثم أعد المحاولة."
            else -> raw.take(220)
        }
    }

    /** يعالج الرابط الراجع من المتصفح. يعيد null عند النجاح أو رسالة الخطأ. */
    fun handleRedirect(ctx: Context, uri: Uri): String? {
        val raw = uri.encodedFragment ?: uri.encodedQuery ?: return "رابط غير صالح"
        val map = HashMap<String, String>()
        for (kv in raw.split("&")) {
            val i = kv.indexOf('=')
            if (i > 0) {
                map[URLDecoder.decode(kv.substring(0, i), "UTF-8")] = URLDecoder.decode(kv.substring(i + 1), "UTF-8")
            }
        }
        val error = map["error_description"] ?: map["error"]
        if (error != null) return friendlyAuthError(error)
        val access = map["access_token"] ?: return "لم يصل رمز الدخول"
        val p = payload(access)
        val exp = System.currentTimeMillis() / 1000 + (map["expires_in"]?.toLongOrNull() ?: 3600L)
        sp(ctx).edit()
            .putString("access", access)
            .putString("refresh", map["refresh_token"] ?: "")
            .putLong("exp", exp)
            .putString("uid", p?.optString("sub") ?: "")
            .putString("email", p?.optString("email") ?: "")
            .putString(
                "picture",
                (p?.optJSONObject("user_metadata")?.optString("avatar_url") ?: "").ifEmpty {
                    p?.optJSONObject("user_metadata")?.optString("picture")
                        ?: ""
                },
            )
            .putString(
                "name",
                (p?.optJSONObject("user_metadata")?.optString("full_name") ?: "").ifEmpty {
                    p?.optJSONObject("user_metadata")?.optString("name") ?: ""
                },
            )
            .apply()
        return null
    }

    /** link=true: يربط حسابك المجهول بـ Google (تبقى تعليقاتك). link=false: دخول بحساب Google موجود. */
    fun startGoogle(ctx: Context, link: Boolean) {
        Thread {
            var url: String? = null
            var err: String? = null
            try {
                val redirect = URLEncoder.encode(REDIRECT, "UTF-8")
                if (link) {
                    val tok = MslSupabase.token(ctx)
                    if (tok == null) {
                        err = "تعذّر تجديد جلسة الضيف الحالية. لا تربط هوية جديدة الآن؛ استخدم «لدي حساب سابق» لتسجيل الدخول إلى حساب Google القديم. لم يتم حذف الحساب أو استبداله."
                    } else {
                        val c = URL(
                            "$BASE/auth/v1/user/identities/authorize?provider=google&redirect_to=$redirect&skip_http_redirect=true",
                        )
                            .openConnection() as HttpURLConnection
                        try {
                            c.connectTimeout = 10_000
                            c.readTimeout = 15_000
                            c.setRequestProperty("Accept", "application/json")
                            c.setRequestProperty("apikey", KEY)
                            c.setRequestProperty("Authorization", "Bearer $tok")
                            val code = c.responseCode
                            val body =
                                (if (code in 200..299) c.inputStream else c.errorStream)
                                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                            if (code in 200..299) {
                                url = JSONObject(body).optString("url")
                            } else {
                                err = if (code == 0) {
                                    "لا يوجد اتصال بالإنترنت"
                                } else {
                                    friendlyAuthError(body).let { message ->
                                        if (message == body.take(220)) "تعذّر بدء الربط ($code): ${body.take(120)}" else message
                                    }
                                }
                            }
                        } finally {
                            c.disconnect()
                        }
                    }
                } else {
                    url = buildString {
                        append("$BASE/auth/v1/authorize?provider=google&redirect_to=$redirect")
                        append("&prompt=select_account")
                        append("&apikey=")
                        append(URLEncoder.encode(KEY, "UTF-8"))
                    }
                }
            } catch (e: Exception) {
                err = "تعذّر الاتصال بالإنترنت"
            }
            val u = url
            val e = err
            Handler(Looper.getMainLooper()).post {
                if (!u.isNullOrEmpty()) {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } else {
                    Toast.makeText(ctx, e ?: "تعذّر بدء تسجيل الدخول", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}

/** يستقبل الرابط manhwaslime://auth الراجع من متصفح Google. */
class AuthCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        val uri = i?.data
        val err = if (uri != null) MslAuth.handleRedirect(this, uri) else "لا توجد بيانات"
        if (err == null) MslCloudSync.syncAfterLogin(this)
        Toast.makeText(
            this,
            if (err ==
                null
            ) {
                "تم تسجيل الدخول بنجاح"
            } else {
                "فشل تسجيل الدخول: $err"
            },
            Toast.LENGTH_LONG,
        ).show()
        val back = Intent(this, MainActivity::class.java)
        back.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )
        startActivity(back)
        finish()
    }
}
