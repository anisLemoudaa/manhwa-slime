package eu.kanade.tachiyomi.mslime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowBack
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MslWalletScreen(private val openEarnOnOpen: Boolean = false) : Screen() {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var transactions by remember { mutableStateOf<List<MslWallet.CoinTransaction>?>(null) }
        var loading by remember { mutableStateOf(MslWallet.enabled) }

        suspend fun reloadTransactions() {
            if (!MslWallet.enabled) return
            loading = true
            transactions = withContext(Dispatchers.IO) { MslWallet.transactions(context) }
            loading = false
        }

        LaunchedEffect(context) { reloadTransactions() }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(MR.strings.coin_wallet_title)) },
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(
                                MaterialSymbols.AutoMirroredRounded.ArrowBack,
                                contentDescription = stringResource(MR.strings.action_bar_up_description),
                            )
                        }
                    },
                )
            },
        ) { contentPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(contentPadding)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MslPageIntro(
                    eyebrow = "رصيدك",
                    title = "المحفظة",
                    subtitle = "إدارة العملات وسجل العمليات.",
                )
                if (MslWallet.enabled) {
                    MslCoinWalletHeader(openStoreInitially = openEarnOnOpen)
                } else {
                    StatusCard(stringResource(MR.strings.coin_wallet_disabled))
                }

                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MslSectionHeading(stringResource(MR.strings.coin_transactions_title))
                    when {
                        !MslWallet.enabled -> StatusCard(stringResource(MR.strings.coin_transactions_unavailable))
                        loading -> StatusCard(stringResource(MR.strings.coin_transactions_loading))
                        transactions == null -> StatusCard(
                            stringResource(MR.strings.coin_transactions_unavailable),
                            onRetry = { scope.launch { reloadTransactions() } },
                        )
                        transactions!!.isEmpty() -> StatusCard(stringResource(MR.strings.coin_transactions_empty))
                        else -> transactions!!.forEach { transaction ->
                            WalletTransactionRow(transaction)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(message: String, onRetry: (() -> Unit)? = null) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MslDesignTokens.cardShape,
        colors = CardDefaults.cardColors(containerColor = MslDesignTokens.surface),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MslDesignTokens.textSecondary,
            )
            if (onRetry != null) {
                Button(onClick = onRetry) { Text("إعادة المحاولة") }
            }
        }
    }
}

@Composable
private fun WalletTransactionRow(transaction: MslWallet.CoinTransaction) {
    val title = when (transaction.kind) {
        "ad_reward" -> stringResource(MR.strings.coin_transaction_ad_reward)
        "play_purchase" -> stringResource(MR.strings.coin_transaction_purchase)
        "download" -> stringResource(MR.strings.coin_transaction_download)
        "download_refund" -> stringResource(MR.strings.coin_transaction_refund)
        "vip_purchase" -> when (transaction.referenceId) {
            "month" -> "اشتراك VIP لمدة شهر"
            "six_months" -> "اشتراك VIP لمدة 6 أشهر"
            "lifetime" -> "اشتراك VIP مدى الحياة"
            else -> "اشتراك VIP"
        }
        "daily_login_reward" -> "مكافأة دخول سابقة — اليوم ${transaction.referenceId?.substringBefore(':') ?: ""}"
        "welcome_bonus" -> "رصيد ترحيبي سابق"
        "reading_task_reward" -> "مكافأة مهام قراءة سابقة"
        "competition_reward" -> "جائزة ترتيب سابقة"
        else -> stringResource(MR.strings.coin_transaction_other)
    }
    val date = remember(transaction.createdAt) {
        runCatching {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
                .withZone(ZoneId.systemDefault())
                .format(Instant.parse(transaction.createdAt))
        }.getOrDefault(transaction.createdAt)
    }
    val amountColor = if (transaction.delta > 0) MslDesignTokens.accentBright else MaterialTheme.colorScheme.error

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MslDesignTokens.cardShape,
        colors = CardDefaults.cardColors(containerColor = MslDesignTokens.surface),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MslDesignTokens.textPrimary,
                )
                Text(
                    text = date,
                    style = MaterialTheme.typography.bodySmall,
                    color = MslDesignTokens.textSecondary,
                )
            }
            Text(
                text = if (transaction.delta > 0) "+${transaction.delta}" else transaction.delta.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = amountColor,
            )
        }
    }
}
