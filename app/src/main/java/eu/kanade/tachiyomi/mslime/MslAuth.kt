package eu.kanade.tachiyomi.mslime

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.widget.Toast
import eu.kanade.tachiyomi.ui.main.MainActivity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import android.content.ContextWrapper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import eu.kanade.tachiyomi.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom

object MslAuth {
    private const val BASE = "https://fqzdvcjekjgpdvomobre.supabase.co"
    private const val KEY = "sb_publishable_NpIFxgCHhuVs3yYqm8ynIA__DQ2A0xs"
    private const val REDIRECT = "manhwaslime://auth"

    private fun sp(ctx: Context) = ctx.getSharedPreferences("msl_auth", Context.MODE_PRIVATE)

    /** حالة واجهة تسجيل الدخول المباشر (داخل التطبيق). */
    var signingIn by mutableStateOf(false)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set

    /** يزداد عند تغيّر الجلسة (دخول/خروج) لتحديث الواجهات التي تعرض الحساب. */
    var sessionRevision by mutableIntStateOf(0)
        private set

    fun clearError() {
        lastError = null
    }

    fun email(ctx: Context): String = sp(ctx).getString("email", "") ?: ""

    fun signOut(ctx: Context) {
        MslChatRealtime.reset()
        sp(ctx).edit().clear().apply()
        sessionRevision++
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
            normalized.contains("unacceptable audience") || normalized.contains("audience in id_token") ->
                "يرفض Supabase معرّف Google الحالي. أضف معرّف Web التالي إلى Authentication > Providers > Google > Authorized Client IDs: ${BuildConfig.GOOGLE_WEB_CLIENT_ID}."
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
        storeSession(ctx, access, map["refresh_token"].orEmpty(), map["expires_in"]?.toLongOrNull() ?: 3600L)
        return null
    }

    private fun storeSession(ctx: Context, access: String, refresh: String, expiresIn: Long) {
        val p = payload(access)
        val exp = System.currentTimeMillis() / 1000 + expiresIn
        sp(ctx).edit()
            .putString("access", access)
            .putString("refresh", refresh)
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
        sessionRevision++
    }

    // ---------------------------------------------------------------------------------------
    // تسجيل الدخول المباشر داخل التطبيق (Credential Manager) بلا متصفح ولا رابط Supabase.
    // ---------------------------------------------------------------------------------------
    private val authScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun nativeSignInAvailable(): Boolean = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    private fun Context.authActivity(): Activity? {
        var c: Context = this
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }

    private fun randomHex(bytes: Int): String =
        ByteArray(bytes).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** نقطة الدخول الوحيدة: دخول مباشر عند التوفر، وإلا المتصفح (الربط بحساب ضيف يبقى عبر المتصفح). */
    fun startGoogle(ctx: Context, link: Boolean) {
        if (!link && nativeSignInAvailable()) {
            val activity = ctx.authActivity()
            if (activity != null) {
                signInNative(activity)
                return
            }
        }
        startGoogleBrowser(ctx, link)
    }

    private fun signInNative(activity: Activity) {
        if (signingIn) return
        signingIn = true
        lastError = null
        authScope.launch {
            var stage = "credential_request"
            try {
                val rawNonce = randomHex(32)
                val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID)
                    .setNonce(sha256Hex(rawNonce))
                    .build()
                val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
                val credential = CredentialManager.create(activity)
                    .getCredential(MutableContextWrapper(activity), request).credential
                if (credential !is CustomCredential ||
                    credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    lastError = "نوع بيانات الدخول غير مدعوم"
                    return@launch
                }
                stage = "id_token_parse"
                val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                val body = JSONObject()
                    .put("provider", "google")
                    .put("id_token", idToken)
                    .put("nonce", rawNonce)
                    .toString()
                stage = "supabase_id_token_exchange"
                val (code, response) = withContext(Dispatchers.IO) {
                    MslSupabase.call("POST", "/auth/v1/token?grant_type=id_token", body, null)
                }
                if (code !in 200..299) {
                    val audienceRejected = response.contains("unacceptable audience", ignoreCase = true) ||
                        response.contains("audience in id_token", ignoreCase = true)
                    if (audienceRejected) {
                        lastError = "إعداد Authorized Client IDs في Supabase لا يقبل رمز Google الحالي. سأفتح تسجيل الدخول عبر المتصفح لمحاولة دخول حسابك القديم. ${friendlyAuthError(response)}"
                        startGoogleBrowser(activity, false)
                    } else {
                        lastError = if (code == 0) "لا يوجد اتصال بالإنترنت" else friendlyAuthError(response)
                    }
                    return@launch
                }
                val json = JSONObject(response)
                val access = json.optString("access_token")
                if (access.isEmpty()) {
                    lastError = "لم يصل رمز الدخول"
                    return@launch
                }
                stage = "store_session"
                val app = activity.applicationContext
                storeSession(app, access, json.optString("refresh_token"), json.optLong("expires_in", 3600L))
                MslCloudSync.syncAfterLogin(app)
                Toast.makeText(activity, "تم تسجيل الدخول بنجاح", Toast.LENGTH_LONG).show()
                activity.recreate()
            } catch (e: CancellationException) {
                throw e
            } catch (e: GetCredentialCancellationException) {
                Log.w("MslAuth", "Google sign-in failed at $stage (${e.javaClass.simpleName})")
                lastError = "تعذّر إكمال اختيار حساب Google داخل التطبيق؛ جارٍ فتح تسجيل الدخول عبر المتصفح."
                startGoogleBrowser(activity, false)
            } catch (e: GetCredentialException) {
                Log.w("MslAuth", "Google sign-in failed at $stage (${e.javaClass.simpleName})")
                // لا حساب Google على الجهاز أو الإعداد غير مكتمل: نعود للمتصفح حتى لا يتعطل الدخول.
                lastError = "تعذّر إكمال تسجيل الدخول المباشر من Google؛ جارٍ فتح المتصفح."
                startGoogleBrowser(activity, false)
            } catch (e: GoogleIdTokenParsingException) {
                Log.w("MslAuth", "Google sign-in failed at $stage (${e.javaClass.simpleName})")
                lastError = "تعذّر قراءة بيانات حساب Google"
            } catch (e: Exception) {
                Log.w("MslAuth", "Google sign-in failed at $stage (${e.javaClass.simpleName})")
                lastError = "تعذّر تسجيل الدخول. تحقق من الإنترنت وأعد المحاولة."
            } finally {
                signingIn = false
            }
        }
    }

    /** link=true: يربط حسابك المجهول بـ Google (تبقى تعليقاتك). link=false: دخول بحساب Google موجود. */
    private fun startGoogleBrowser(ctx: Context, link: Boolean) {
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
