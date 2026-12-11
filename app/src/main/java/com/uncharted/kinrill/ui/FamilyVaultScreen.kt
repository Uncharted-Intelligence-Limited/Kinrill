package com.uncharted.kinrill.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uncharted.kinrill.R
import com.uncharted.kinrill.WalletUiState
import com.uncharted.kinrill.data.DefaultReferenceCurrency
import com.uncharted.kinrill.data.MarketPrices
import com.uncharted.kinrill.data.referenceMoneyFormatter
import com.uncharted.kinrill.domain.AllowanceFunding
import com.uncharted.kinrill.domain.AllowancePaymentFailure
import com.uncharted.kinrill.domain.MaxTokenAmount
import com.uncharted.kinrill.domain.UsdcDecimals
import com.uncharted.kinrill.domain.FamilyAction
import com.uncharted.kinrill.domain.FamilyLink
import com.uncharted.kinrill.domain.FamilyAlertPage
import com.uncharted.kinrill.domain.FamilyReceipt
import com.uncharted.kinrill.domain.SavingsEarnings
import com.uncharted.kinrill.domain.SolHistory
import com.uncharted.kinrill.domain.SolDecimals
import com.uncharted.kinrill.domain.SpendingLimit
import com.uncharted.kinrill.domain.SpendingPeriod
import com.uncharted.kinrill.domain.allowanceFunding
import com.uncharted.kinrill.domain.calculateCoverage
import com.uncharted.kinrill.domain.estimateBorrowInterest
import com.uncharted.kinrill.domain.estimateCreditScenario
import com.uncharted.kinrill.domain.formatAmount
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.math.BigDecimal
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

private enum class Page(val label: String) {
    Home("Home"), Earn("Earn"), Credit("Credit"), Family("Family"), Activity("Activity")
}

private enum class Input { Wallet, Budget, Code, Request }
private val forest = Color(0xFF204C38)
private val lime = Color(0xFFE4F5B6)
private val softWhite = Color(0xFFF3F8EA)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FamilyVaultScreen(
    state: WalletUiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSwitchWallet: (String) -> Unit,
    onRefresh: () -> Unit,
    onLoadOlderActivity: () -> Unit = {},
    onLoadSettlementContributions: () -> Unit = {},
    onRefreshWalletFunds: () -> Unit = {},
    onDismissWalletSetup: () -> Unit = {},
    onBudget: (String, Long) -> Unit,
    onSaveEarningsShare: (Int?, Long) -> Unit = { _, _ -> },
    onReferenceCurrency: (String) -> Unit = {},
    onOpenCode: (String) -> Unit,
    onScanCode: () -> Unit,
    onDismissMessage: () -> Unit,
    onPrepare: (FamilyAction, Map<String, String>) -> Unit,
    onApprove: () -> Unit,
    onCancelReview: () -> Unit,
    onClearAllowancePaymentFailure: () -> Unit = {},
    onClearIncoming: () -> Unit,
    onRequestApproval: (Map<String, String>) -> Unit,
    onCheckSentPayment: (String) -> Unit = {},
    onRetryPaymentDelivery: (String) -> Unit = {},
    onWithdrawSentPayment: (String) -> Unit = {},
    onShareSentPayment: (String) -> Unit = {},
    onOpenPaymentInbox: () -> Unit = {},
    onRefreshPaymentInbox: () -> Unit = {},
    onDismissApprovals: () -> Unit,
    onAlerts: (Boolean) -> Unit,
    onPaymentRequestAlerts: (Boolean) -> Unit = {},
    onAlertOpened: () -> Unit = {},
    onMarketHistory: () -> Unit = {},
    onReserveLiquidity: () -> Unit = {},
    onRetryLink: () -> Unit = {},
    onDismissLink: () -> Unit = {},
    onSwitchFamily: (String) -> Unit = {},
    onRenameFamily: (String) -> Unit = {},
    onArchiveFamily: () -> Unit = {},
    onClearIncomingPaymentRequest: () -> Unit = {},
    onDeclinePaymentRequest: (String) -> Unit = {},
    onRemovePaymentRequest: (String) -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(Page.Home) }
    var input by rememberSaveable { mutableStateOf<Input?>(null) }
    var field by rememberSaveable { mutableStateOf("") }
    var budgetDraftWallet by rememberSaveable { mutableStateOf<String?>(null) }
    var budgetDraftFamily by rememberSaveable { mutableStateOf<String?>(null) }
    var budgetDraftRevision by rememberSaveable { mutableStateOf(0L) }
    var action by rememberSaveable(state.address, state.family) { mutableStateOf<FamilyAction?>(null) }
    var approvalOnly by rememberSaveable(state.address, state.family) { mutableStateOf(false) }
    var reserveScenario by rememberSaveable(state.address, state.family) { mutableStateOf(false) }
    var creditPlan by rememberSaveable(state.address, state.family) { mutableStateOf(false) }
    var earningsPlan by rememberSaveable(state.address, state.family) { mutableStateOf(false) }
    var shareEarnings by rememberSaveable(state.address, state.family) { mutableStateOf(false) }
    var showFamilyVaults by rememberSaveable(state.address) { mutableStateOf(false) }
    var showSettlement by rememberSaveable(state.address, state.family) { mutableStateOf(false) }
    var showAdministrators by rememberSaveable(state.address, state.family) { mutableStateOf(false) }
    var showReferenceCurrencies by rememberSaveable(state.address) { mutableStateOf(false) }
    var selectedPaymentRequestId by rememberSaveable(state.address, state.family) { mutableStateOf<String?>(null) }
    var planningPaymentFunding by rememberSaveable(state.address, state.family, selectedPaymentRequestId) { mutableStateOf(false) }
    var selectedSentRequestId by rememberSaveable(state.address, state.family) { mutableStateOf<String?>(null) }
    var selectedReceiptId by rememberSaveable(state.address, state.family) { mutableStateOf<String?>(null) }
    var recipientListAllowance by rememberSaveable(state.address, state.family) { mutableStateOf<String?>(null) }
    var revocationMember by rememberSaveable(state.address, state.family) { mutableStateOf<String?>(null) }
    var activityMember by rememberSaveable(state.address, state.family) { mutableStateOf<String?>(null) }
    var activityAllowance by rememberSaveable(state.address, state.family) { mutableStateOf<String?>(null) }
    var seedAddress by rememberSaveable { mutableStateOf("") }
    var seedAmount by rememberSaveable { mutableStateOf("") }
    var seedLimit by rememberSaveable(state.address, state.family) { mutableStateOf<String?>(null) }
    var seedRecipients by rememberSaveable { mutableStateOf("") }
    var seedPeriod by rememberSaveable { mutableStateOf(SpendingPeriod.Month) }
    var invitationFamily by rememberSaveable(state.address, state.family) { mutableStateOf<String?>(null) }
    var merchantNote by rememberSaveable(state.address, state.family) { mutableStateOf<String?>(null) }
    var vault by rememberSaveable { mutableStateOf("spending") }
    var moveDestination by rememberSaveable(state.address, state.family) { mutableStateOf<String?>(null) }
    var qr by rememberSaveable(state.address, state.family) { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val canViewSavingsAndCredit = state.admin || state.family == null
    val pages = if (canViewSavingsAndCredit) Page.entries else listOf(Page.Home, Page.Family, Page.Activity)
    val activeTab = tab.takeIf { it in pages } ?: Page.Home
    val pageScroll = rememberScrollState()
    val budgetSection = remember { BringIntoViewRequester() }
    val selectedPayment = state.paymentRequests.firstOrNull { state.admin && it.id == selectedPaymentRequestId && it.approval.family == state.family }
    val pendingProposals = state.proposals.takeIf { state.admin && activeTab == Page.Family && selectedPayment == null }.orEmpty()
    val selectedSentRequest = state.sentPaymentRequests.firstOrNull { it.id == selectedSentRequestId }
    val ownAllowances = state.limits.filter { it.member == state.address }
    val visibleAllowances = if (state.admin) state.limits else ownAllowances
    val allowancesByMember = state.limits.groupBy { it.member }
    val familyName = state.savedFamilies.firstOrNull { it.address == state.family }?.name
    val activity = if (state.admin) state.receipts else state.address?.let { wallet ->
        state.receipts.filter { it.activityWallet == wallet || it.feePayer == wallet }
    }.orEmpty()
    val activityReceipts = (activity + state.submittedReceipts).distinctBy(FamilyReceipt::id).sortedWith(
        compareByDescending<FamilyReceipt> { it.status in setOf("Awaiting confirmation", "Checking wallet submission") }
            .thenByDescending { it.timestampSeconds ?: it.submittedAtSeconds ?: 0L }
            .thenByDescending { it.slot ?: 0L },
    )
    val selectedReceipt = selectedReceiptId?.let { selected ->
        val resolved = state.submittedReceipts.firstOrNull { it.localId == selected }?.id ?: selected
        activityReceipts.firstOrNull { it.id == resolved }
    }
    val budgetDraftAvailable = state.address == budgetDraftWallet && state.family == budgetDraftFamily &&
        (state.family == null || state.admin)
    LaunchedEffect(budgetDraftAvailable) {
        if (input == Input.Budget && !budgetDraftAvailable) input = null
    }
    fun openAction(
        kind: FamilyAction, target: String = "spending", address: String = "", amount: String = "", request: Boolean = false,
        merchant: FamilyLink.MerchantDetails? = null, currentLimit: SpendingLimit? = null, destination: String? = null,
        forInvitation: String? = null,
    ) {
        if (kind == FamilyAction.Pay && !request) onClearAllowancePaymentFailure()
        action = kind
        approvalOnly = request
        seedAddress = currentLimit?.member ?: address
        seedAmount = currentLimit?.amount?.toBigDecimal(UsdcDecimals)?.stripTrailingZeros()?.toPlainString() ?: amount
        seedLimit = currentLimit?.address
        seedRecipients = currentLimit?.recipients?.sorted()?.joinToString(", ").orEmpty()
        seedPeriod = currentLimit?.period ?: SpendingPeriod.Month
        invitationFamily = forInvitation
        merchantNote = merchant?.let {
            listOfNotNull("Solana Pay QR · Devnet USDC", it.label, it.message).joinToString("\n")
        }
        vault = target
        moveDestination = destination
    }
    LaunchedEffect(state.incoming) {
        state.incoming?.let { link ->
            tab = Page.Family
            when (link.kind) {
                FamilyLink.Kind.Member -> openAction(FamilyAction.Limit, address = link.address,
                    currentLimit = state.limits.singleOrNull { it.member == link.address }, forInvitation = link.targetFamily)
                FamilyLink.Kind.Pay -> openAction(
                    if (state.admin) FamilyAction.DirectPay else FamilyAction.Pay, address = link.address, amount = link.amount.orEmpty(),
                    merchant = link.merchant,
                )
                FamilyLink.Kind.Family -> Unit
            }
            onClearIncoming()
        }
    }
    LaunchedEffect(activeTab) { if (activeTab == Page.Credit) onMarketHistory() }
    LaunchedEffect(activeTab, state.admin, state.family, state.address) {
        if (activeTab == Page.Family && state.admin && state.family != null) onRefreshPaymentInbox()
    }
    LaunchedEffect(state.review) {
        if (state.review?.action == FamilyAction.Pay && action == FamilyAction.Pay && !approvalOnly) action = null
    }
    LaunchedEffect(activeTab, selectedPaymentRequestId, planningPaymentFunding) {
        if (state.alertPage == null) pageScroll.scrollTo(0)
    }
    LaunchedEffect(state.pendingLink?.retryable) {
        if (state.pendingLink?.retryable == true) pageScroll.scrollTo(0)
    }
    LaunchedEffect(state.alertPage, state.admin, state.address, state.family, activeTab, selectedPaymentRequestId) {
        val alert = state.alertPage?.takeIf { state.admin } ?: return@LaunchedEffect
        val target = when (alert) {
            FamilyAlertPage.Budget -> Page.Home
            FamilyAlertPage.Credit -> Page.Credit
            FamilyAlertPage.PaymentRequests, FamilyAlertPage.Proposals -> Page.Family
        }
        if (selectedPaymentRequestId != null || activeTab != target) {
            selectedPaymentRequestId = null
            tab = target
            return@LaunchedEffect
        }
        if (alert == FamilyAlertPage.Budget) {
            withFrameNanos { }
            budgetSection.bringIntoView()
        } else {
            pageScroll.scrollTo(0)
            if (alert == FamilyAlertPage.PaymentRequests) onRefreshPaymentInbox()
        }
        onAlertOpened()
    }
    LaunchedEffect(state.incomingPaymentRequestId) {
        state.incomingPaymentRequestId?.let {
            selectedPaymentRequestId = it
            tab = Page.Family
            onClearIncomingPaymentRequest()
        }
    }
    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbar.showSnackbar(message, withDismissAction = true, duration = SnackbarDuration.Indefinite)
            onDismissMessage()
        }
    }
    val colors = MaterialTheme.colorScheme
    FamilyScaffold(
        pages = pages, activeTab = activeTab, snackbar = snackbar,
        subtitle = state.family?.let { familyName ?: "Vault ${shorten(it)}" },
        walletLabel = state.address?.let(::shorten) ?: "Wallet", loading = state.isLoading,
        onWallet = { input = Input.Wallet }, onNavigate = { tab = it },
    ) { padding, stackAccountValues ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(pageScroll)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (state.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (activeTab == Page.Home && !state.walletFundsLoading && state.walletFunds?.solLamports?.signum() == 0) {
                    Panel {
                        Text("This wallet needs test SOL for fees.", style = MaterialTheme.typography.titleMedium)
                        FilledTonalButton(onClick = { input = Input.Wallet }) { Text("Get test funds") }
                    }
                }
                state.pendingLink?.let { link ->
                    Panel {
                        Text(link.title, style = MaterialTheme.typography.titleMedium)
                        Text(link.detail, color = colors.onSurfaceVariant)
                        if (link.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            link.memberReply?.let { reply ->
                                FilledTonalButton(onClick = { qr = reply.encode() }) { Text("Show wallet code") }
                            }
                            if (link.connecting) FilledTonalButton(onClick = onConnect, enabled = !state.isLoading) {
                                Text("Connect wallet")
                            }
                            if (link.retryable) {
                                if (link.memberReply == null) FilledTonalButton(onClick = onRetryLink) { Text("Try again") }
                                else TextButton(onClick = onRetryLink) { Text("Try again") }
                                if (state.accounts.size > 1) OutlinedButton(onClick = { input = Input.Wallet }) { Text("Switch wallet") }
                            }
                            TextButton(onClick = onDismissLink) { Text("Dismiss link") }
                        }
                    }
                }
                if (selectedPayment != null && activeTab == Page.Family) {
                    PaymentRequestPanel(
                        entry = selectedPayment,
                        state = state,
                        planning = planningPaymentFunding,
                        onBack = {
                            if (planningPaymentFunding) planningPaymentFunding = false
                            else selectedPaymentRequestId = null
                        },
                        onDecline = { onDeclinePaymentRequest(selectedPayment.id) },
                        onRemove = { onRemovePaymentRequest(selectedPayment.id); selectedPaymentRequestId = null },
                        onPlan = { planningPaymentFunding = true },
                        onPayment = { onPrepare(FamilyAction.DirectPay, mapOf("approvalId" to selectedPayment.id)) },
                        onTransfer = { source, amount -> openAction(FamilyAction.Move, source, destination = "spending",
                            amount = amount.toBigDecimal(UsdcDecimals).stripTrailingZeros().toPlainString()) },
                        onRedeem = { amount -> openAction(FamilyAction.Redeem, amount = amount.toBigDecimal(UsdcDecimals).stripTrailingZeros().toPlainString()) },
                        onBorrow = { amount -> openAction(FamilyAction.Borrow, amount = amount.toBigDecimal(UsdcDecimals).stripTrailingZeros().toPlainString()) },
                        onRefresh = onRefresh,
                    )
                }
                if (state.admin && activeTab == Page.Home && state.proposals.isNotEmpty()) {
                    FilledTonalButton(onClick = { tab = Page.Family }) { Text("Review pending proposals") }
                }
                if (pendingProposals.isNotEmpty()) {
                    Text("Pending proposals", style = MaterialTheme.typography.titleLarge)
                }
                pendingProposals.forEach { proposal ->
                    val openUri = LocalUriHandler.current
                    Panel {
                        Text("Proposal #${proposal.index}", style = MaterialTheme.typography.titleMedium)
                        Text(proposal.description, color = colors.onSurfaceVariant)
                        if (proposal.reviewHash == null) Text("Full review is unavailable in Kinrill. Inspect the proposal in Explorer.",
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        Text(if (proposal.status == "Approved") "Approved by ${proposal.approved.size}"
                            else "${proposal.approved.size} of ${state.approvalThreshold} approvals")
                        if (proposal.cancelled.isNotEmpty()) Text("${proposal.cancelled.size} of ${state.approvalThreshold} cancellation votes")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val fields = mapOf("index" to proposal.index)
                            val reviewed = proposal.reviewHash?.let { fields + ("reviewHash" to it) }
                            if (proposal.status == "Approved") {
                                if (reviewed != null) FilledTonalButton(onClick = { onPrepare(FamilyAction.Execute, reviewed) },
                                    enabled = !state.isLoading) { Text("Review execution") }
                                if (state.address !in proposal.cancelled) OutlinedButton(onClick = { onPrepare(FamilyAction.Cancel, fields) }, enabled = !state.isLoading) {
                                    Text("Review cancellation")
                                }
                            } else {
                                if (reviewed != null && state.address !in proposal.approved) FilledTonalButton(
                                    onClick = { onPrepare(FamilyAction.Approve, reviewed) }, enabled = !state.isLoading) { Text("Review approval") }
                                if (state.address in proposal.rejected) {
                                    Text("You voted to reject", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    OutlinedButton(onClick = { onPrepare(FamilyAction.Reject, fields) }, enabled = !state.isLoading) {
                                        Text("Review rejection")
                                    }
                                }
                            }
                            proposal.address?.let { address ->
                                TextButton(onClick = { openUri.openUri("https://explorer.solana.com/address/$address?cluster=devnet") }) {
                                    Text("Open proposal")
                                }
                            }
                        }
                    }
                }
                when (activeTab) {
                    Page.Home -> if (state.family != null && !state.admin) {
                        MemberHome(
                            limits = ownAllowances, chainTime = state.chainTime, loading = state.familyAccessLoading,
                            payments = activity.filter { it.member == state.address && it.status == "Confirmed" }.take(3),
                            sentRequestCount = state.sentPaymentRequests.size,
                            prices = state.priceSnapshot, currencyCode = state.referenceCurrency, onCurrency = { showReferenceCurrencies = true },
                            onScan = onScanCode, onRequest = { openAction(FamilyAction.Pay, request = true) },
                            onOpenFamily = { tab = Page.Family }, onActivity = { tab = Page.Activity }, onRefresh = onRefresh,
                            onReceipt = { selectedReceiptId = it },
                        )
                    } else {
                        Home(
                            state = state,
                            budgetSectionModifier = Modifier.bringIntoViewRequester(budgetSection),
                            onConnect = onConnect,
                            onOpenCode = { field = ""; input = Input.Code },
                            onCreate = { onPrepare(FamilyAction.Create, emptyMap()) },
                            onBudget = {
                                field = formatAmount(state.budget, minimumDecimals = 0).replace(",", "")
                                budgetDraftWallet = state.address
                                budgetDraftFamily = state.family
                                budgetDraftRevision = state.budgetRevision
                                input = Input.Budget
                            },
                            onReserveScenario = { reserveScenario = true },
                            onCurrency = { showReferenceCurrencies = true },
                            stackAccountValues = stackAccountValues,
                            navigate = { tab = it },
                        )
                    }
                    Page.Earn -> {
                        Title("Earn", "USDC savings for the household")
                        if (state.family == null) Panel {
                            Text("Create a family to supply USDC to Kamino Lend.", color = colors.onSurfaceVariant)
                            if (state.address == null) Button(onClick = onConnect) { Text("Connect wallet") }
                            else Button(onClick = { onPrepare(FamilyAction.Create, emptyMap()) }, enabled = !state.isLoading) {
                                Text("Create family")
                            }
                        } else Panel {
                            Metric("Supplied to Kamino Lend", state.savingsSupplied?.let(::usdc) ?: "—")
                            Metric("Ready to supply", state.savings?.let(::usdc) ?: "—")
                            Metric("SOL for account setup", state.savingsSol?.let { "${formatAmount(it, 9)} SOL" } ?: "—")
                            state.market?.optDouble("supplyApy")?.takeIf(Double::isFinite)?.let {
                                Text("Variable supply APY: ${percent(it)}", color = colors.onSurfaceVariant)
                            }
                            if (state.admin) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { openAction(FamilyAction.Supply) }, enabled = !state.isLoading) { Text("Supply") }
                                FilledTonalButton(onClick = { openAction(FamilyAction.Redeem) }, enabled = !state.isLoading) { Text("Redeem") }
                                OutlinedButton(onClick = { openAction(FamilyAction.Fund, "savings") }) { Text("Add USDC") }
                                OutlinedButton(onClick = { openAction(FamilyAction.FundSol, "savings") }) { Text("Add SOL for rent") }
                                OutlinedButton(onClick = { openAction(FamilyAction.Move, "savings") }) { Text("Move USDC") }
                            } else OutlinedButton(onClick = onRefresh) { Text("Refresh position") }
                        }
                        if (state.admin && (state.family != null || state.earnings != null)) {
                            SavingsHistory(state.earnings, state.earningsSharePercent, state.isLoading, onRefresh) { shareEarnings = true }
                        }
                        if (state.admin) OutlinedButton(onClick = { earningsPlan = true }) { Text("Plan earnings sharing") }
                    }
                    Page.Credit -> {
                        Title("Credit", "SOL-backed USDC borrowing")
                        if (state.family != null) Panel {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                maxItemsInEachRow = if (stackAccountValues) 1 else 2,
                            ) {
                                Metric("SOL collateral", state.collateral?.let { "${formatAmount(it, 9)} SOL" } ?: "—", Modifier.weight(1f))
                                Metric("Unpledged SOL", state.creditSol?.let { "${formatAmount(it, 9)} SOL" } ?: "—", Modifier.weight(1f))
                                Metric("USDC debt", state.debt?.let(::usdc) ?: "—", Modifier.weight(1f))
                                Metric("Ready to move or repay", state.creditUsdc?.let(::usdc) ?: "—", Modifier.weight(1f))
                            }
                            val oracles = state.market?.optJSONObject("oraclePrices")
                            val maxBorrow = state.market?.optString("maxBorrow")?.toBigIntegerOrNull()
                            if (oracles != null) Metric("Estimated available to borrow", usdc(maxBorrow ?: BigInteger.ZERO))
                            state.market?.optDouble("borrowApy")?.takeIf(Double::isFinite)?.let {
                                Text("Variable borrow APY: ${percent(it)}", color = colors.onSurfaceVariant)
                                val interest = state.debt?.takeIf { debt -> debt.signum() > 0 }?.let { debt -> estimateBorrowInterest(debt, it, 30) }
                                if (interest != null) {
                                    Metric("Estimated interest over 30 days", usdc(interest))
                                    Text("Assumes today’s APY and an unchanged loan balance.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                            if (state.debt?.signum() == 1) CreditPositionRisk(state.market)
                            else if (oracles == null) Text("Kamino oracle prices are unavailable. Refresh before borrowing.", color = colors.onSurfaceVariant)
                            if (state.admin) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { openAction(FamilyAction.Borrow) }, enabled = !state.isLoading && oracles != null && maxBorrow != null && maxBorrow.signum() > 0) { Text("Borrow") }
                                FilledTonalButton(onClick = { openAction(FamilyAction.Repay) }, enabled = !state.isLoading) { Text("Repay") }
                                OutlinedButton(onClick = { openAction(FamilyAction.FundSol, "credit") }) { Text("Add SOL") }
                                OutlinedButton(onClick = { openAction(FamilyAction.Collateralize) }) { Text("Post collateral") }
                                OutlinedButton(onClick = { openAction(FamilyAction.Release) }) { Text("Release") }
                                OutlinedButton(onClick = { openAction(FamilyAction.Fund, "credit") }) { Text("Add USDC") }
                                OutlinedButton(onClick = { openAction(FamilyAction.Move, "credit") }) { Text("Move USDC") }
                            }
                            OutlinedButton(onClick = { onRefresh(); onMarketHistory() }) { Text("Refresh market") }
                        }
                        FilledTonalButton(onClick = { creditPlan = true }) { Text("Test planned borrowing") }
                        StressTest(state, onMarketHistory)
                    }
                    Page.Family -> {
                        Title("Family", "Shared spending with independent wallets")
                        if (state.admin && selectedPayment == null && state.family != null &&
                            (state.address != null || state.paymentRequests.isNotEmpty())) {
                            PaymentRequestList(state, onOpen = { selectedPaymentRequestId = it }, onSync = onOpenPaymentInbox,
                                onAlerts = { onPaymentRequestAlerts(!state.paymentRequestAlertsEnabled) })
                        }
                        Panel {
                            if (state.admin) Metric("Spending vault", state.spending?.let(::usdc) ?: "—")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (state.address == null) Button(onClick = onConnect) { Text("Connect wallet") }
                                else {
                                    if (state.family == null) Button(onClick = { onPrepare(FamilyAction.Create, emptyMap()) }, enabled = !state.isLoading) { Text("Create family") }
                                    if (state.family != null || state.savedFamilies.isNotEmpty()) {
                                        OutlinedButton(onClick = { showFamilyVaults = true }, enabled = !state.isLoading) { Text("Manage vaults") }
                                    }
                                    FilledTonalButton(onClick = onScanCode) { Text("Scan QR") }
                                    TextButton(onClick = { field = ""; input = Input.Code }) { Text("Open QR code") }
                                    if (state.family != null && (state.admin || ownAllowances.isNotEmpty())) {
                                        OutlinedButton(onClick = { openAction(FamilyAction.Fund) }) { Text("Add funds") }
                                        OutlinedButton(onClick = { openAction(if (state.admin) FamilyAction.DirectPay else FamilyAction.Pay) }) { Text("Pay") }
                                        if (state.admin) OutlinedButton(onClick = { openAction(FamilyAction.Move) }) { Text("Move USDC") }
                                        if (state.admin && state.spending?.signum() == 1) {
                                            OutlinedButton(onClick = { showSettlement = true }, enabled = !state.isLoading) { Text("Settle balance") }
                                        }
                                        if (state.admin && state.liquidSol?.signum() == 1) {
                                            OutlinedButton(onClick = { openAction(FamilyAction.WithdrawSol) }, enabled = !state.isLoading) { Text("Withdraw SOL") }
                                        }
                                        if (!state.admin) OutlinedButton(onClick = { openAction(FamilyAction.Fund, "credit") }) {
                                            Text("Contribute to repayment")
                                        }
                                    }
                                }
                            }
                        }
                        val wallet = state.address
                        if (wallet != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { qr = FamilyLink(FamilyLink.Kind.Member, wallet).encode() }) { Text("My wallet QR") }
                            OutlinedButton(onClick = { field = ""; input = Input.Request }) { Text("Payment QR") }
                            state.family?.takeIf { state.admin }?.let { family ->
                                OutlinedButton(onClick = { qr = FamilyLink(FamilyLink.Kind.Family, family).encode() }) { Text("Family QR") }
                            }
                        }
                        if (state.admin) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { openAction(FamilyAction.Limit) }, enabled = !state.isLoading) { Text("Set allowance") }
                            OutlinedButton(onClick = { showAdministrators = true }, enabled = !state.isLoading && state.administrators.isNotEmpty()) {
                                Text("Manage administrators")
                            }
                        }
                        if (state.admin && state.limits.isNotEmpty()) {
                            AllowanceFundingPanel(
                                funding = allowanceFunding(state.limits, state.spending, state.chainTime),
                                refreshing = state.familyAccessLoading,
                                canFund = state.address != null && !state.isLoading && !state.familyAccessLoading,
                                onFund = { amount ->
                                    openAction(FamilyAction.Fund, amount = amount.toBigDecimal(UsdcDecimals).stripTrailingZeros().toPlainString())
                                },
                            )
                        }
                        visibleAllowances.forEach { limit ->
                            Panel {
                                Metric(if (state.admin) shorten(limit.member) else "Available allowance", usdc(limit.available(state.chainTime)))
                                AllowanceUsage(limit, state.chainTime)
                                if (limit.recipients.isEmpty()) {
                                    Text("No approved recipients in Kinrill", style = MaterialTheme.typography.bodySmall)
                                } else TextButton(onClick = { recipientListAllowance = limit.address }) {
                                    val count = limit.recipients.size
                                    Text(if (count == 1) "1 approved recipient" else "$count approved recipients")
                                }
                                if (state.admin) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = {
                                        activityMember = null
                                        activityAllowance = limit.address
                                        tab = Page.Activity
                                    }) { Text("View allowance activity") }
                                    TextButton(onClick = { openAction(FamilyAction.Limit, currentLimit = limit) }) { Text("Edit allowance") }
                                    TextButton(onClick = { onPrepare(FamilyAction.Revoke, mapOf("limit" to limit.address)) },
                                        enabled = !state.isLoading && !state.familyAccessLoading) { Text("Revoke") }
                                    val memberAllowances = allowancesByMember.getValue(limit.member)
                                    if (memberAllowances.first() == limit && memberAllowances.size > 1) {
                                        TextButton(onClick = { revocationMember = limit.member },
                                            enabled = !state.isLoading && !state.familyAccessLoading) { Text("Revoke all for this wallet") }
                                    }
                                }
                            }
                        }
                        if (state.admin) Panel {
                            Text("Family vault alerts", style = MaterialTheme.typography.titleMedium)
                            Text("Get reminders for proposals that need your vote, spending, USDC funding, reserve coverage and collateral risk.",
                                color = colors.onSurfaceVariant)
                            OutlinedButton(onClick = { onAlerts(!state.alertsEnabled) }) { Text(if (state.alertsEnabled) "Turn off alerts" else "Turn on alerts") }
                        }
                    }
                    Page.Activity -> {
                        Title("Activity", "Receipts on Solana Devnet")
                        if (state.sentPaymentRequests.isNotEmpty()) {
                            SentPaymentRequestList(state.sentPaymentRequests) { selectedSentRequestId = it }
                        }
                        val members = if (state.admin) {
                            (state.limits.map { it.member } + activity.mapNotNull { it.activityWallet }).distinct().sorted()
                        } else emptyList()
                        val memberFilter = activityMember?.takeIf { state.admin && it in members }
                        val allowanceFilter = activityAllowance?.takeIf { state.admin }
                        val receipts = activityReceipts.filter { receipt ->
                            (memberFilter == null || receipt.activityWallet == memberFilter) &&
                                (allowanceFilter == null || receipt.allowance == allowanceFilter || allowanceFilter in receipt.allowances)
                        }
                        Panel {
                            if (members.isNotEmpty() || allowanceFilter != null) {
                                Text("Filter activity", style = MaterialTheme.typography.titleSmall)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected = memberFilter == null && allowanceFilter == null, onClick = {
                                        activityMember = null
                                        activityAllowance = null
                                    },
                                        label = { Text("All activity") })
                                    if (allowanceFilter != null) FilterChip(
                                        selected = true, onClick = { activityAllowance = null },
                                        label = { Text("Allowance ${shorten(allowanceFilter)}") },
                                    )
                                    members.forEach { member ->
                                        FilterChip(selected = memberFilter == member, onClick = {
                                            activityAllowance = null
                                            activityMember = member
                                        },
                                            label = { Text(if (member == state.address) "Your wallet" else shorten(member)) })
                                    }
                                }
                            }
                            if (state.activityError) Text("Activity could not be loaded. Try again.", color = colors.error)
                            else if (state.activityDetailsIncomplete) {
                                Text("Some transaction details are temporarily unavailable.")
                            } else if (receipts.isEmpty()) {
                                Text(when {
                                    state.activityLoading -> "Loading activity…"
                                    allowanceFilter != null -> "No loaded transactions for this allowance."
                                    memberFilter != null -> "No loaded transactions for this wallet."
                                    state.family == null -> "Join a family to see its transactions."
                                    else -> "No confirmed family transactions yet."
                                })
                            }
                            if (state.family != null || state.submittedReceipts.isNotEmpty()) {
                                OutlinedButton(onClick = onRefresh, enabled = !state.activityLoading) { Text("Refresh") }
                            }
                        }
                        receipts.forEach { receipt -> ReceiptRow(receipt, state.address) { selectedReceiptId = receipt.id } }
                        if (state.activityCursor != null) {
                            FilledTonalButton(onClick = onLoadOlderActivity, enabled = !state.activityLoading && !state.familyAccessLoading) {
                                Text(if (state.activityLoading) "Loading activity…" else "Load older activity")
                            }
                        }
                    }
                }
                Spacer(Modifier.size(2.dp))
            }
        }
    }

    if (state.walletSetupRequired) WalletSetupDialog(onDismissWalletSetup)
    selectedReceipt?.let { ReceiptDialog(it) { selectedReceiptId = null } }
    visibleAllowances.firstOrNull { it.address == recipientListAllowance }?.let { allowance ->
        AlertDialog(
            onDismissRequest = { recipientListAllowance = null },
            title = { Text("Approved recipients") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    allowance.recipients.sorted().forEach { recipient ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            SelectionContainer { Text(recipient, style = MaterialTheme.typography.bodyMedium) }
                            if (!state.admin) TextButton(onClick = {
                                recipientListAllowance = null
                                openAction(FamilyAction.Pay, address = recipient)
                            }) { Text("Pay this wallet") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { recipientListAllowance = null }) { Text("Done") } },
        )
    }
    revocationMember?.takeIf { state.admin }?.let { member ->
        val addresses = allowancesByMember[member].orEmpty().map { it.address }.distinct().sorted()
        val shared = state.limits.any { it.address in addresses && it.member != member }
        AlertDialog(
            onDismissRequest = { revocationMember = null },
            title = { Text("Revoke wallet allowances") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectionContainer { Text(member, style = MaterialTheme.typography.bodyMedium) }
                    if (shared) Text("This wallet shares an allowance with other wallets. Review each shared allowance individually to see who will lose access.")
                    else if (addresses.size < 2) Text("The wallet’s allowances changed. Close this dialog and review the current allowances.")
                    else Text("Remove these ${addresses.size} USDC allowances in one Squads proposal.")
                    addresses.forEach { address ->
                        SelectionContainer { Text(address, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { revocationMember = null }) { Text("Close") } },
            confirmButton = {
                TextButton(onClick = {
                    revocationMember = null
                    onPrepare(FamilyAction.Revoke, mapOf("member" to member, "limits" to addresses.joinToString(",")))
                }, enabled = !shared && addresses.size > 1 && !state.isLoading && !state.familyAccessLoading) {
                    Text("Review revocation")
                }
            },
        )
    }
    if (reserveScenario && state.admin) {
        LaunchedEffect(Unit) { onReserveLiquidity() }
        ReserveScenarioDialog(state, onRefreshLiquidity = onReserveLiquidity) { reserveScenario = false }
    }
    if (creditPlan && canViewSavingsAndCredit) CreditPlanDialog(state) { creditPlan = false }
    if (earningsPlan && state.admin) {
        EarningsPlanDialog(state.savingsSupplied, state.market?.optDouble("supplyApy"), state.earningsSharePercent,
            state.earningsShareRevision, state.isLoading, state.message, onRefresh,
            onSaveEarningsShare.takeIf { state.family != null }) { earningsPlan = false }
    }
    if (shareEarnings && state.admin) state.earnings?.let { earnings ->
        EarningsShareDialog(earnings, state.earningsSharePercent, onDismiss = { shareEarnings = false }) { amount ->
            shareEarnings = false
            onPrepare(FamilyAction.ShareYield, mapOf("amount" to amount))
        }
    }
    if (showFamilyVaults && state.address != null) {
        FamilyVaultDirectoryDialog(
            vaults = state.savedFamilies,
            active = state.family,
            onClose = { showFamilyVaults = false },
            onSwitch = { address -> showFamilyVaults = false; onSwitchFamily(address) },
            onCreate = { showFamilyVaults = false; onPrepare(FamilyAction.Create, emptyMap()) },
            onRename = onRenameFamily,
            onArchive = onArchiveFamily.takeIf { state.admin && state.family != null && !state.isLoading },
        )
    }
    if (showSettlement && state.admin) {
        LaunchedEffect(state.family, state.address) { onLoadSettlementContributions() }
        SettlementDialog(state.spending, state.settlementContributions, state.settlementContributionsLoading,
            onRefreshContributions = onLoadSettlementContributions, onClose = { showSettlement = false }) { entries ->
            val payload = JSONArray(entries.map { entry -> JSONObject()
                .put("recipient", entry.recipient).put("amount", entry.amount.toBigDecimal(UsdcDecimals).toPlainString()) })
            showSettlement = false
            onPrepare(FamilyAction.Settle, mapOf("settlement" to payload.toString()))
        }
    }
    if (showAdministrators && state.admin) {
        AdministratorDialog(
            state = state,
            onClose = { showAdministrators = false },
            onAdd = { showAdministrators = false; openAction(FamilyAction.AddAdministrator) },
            onRemove = { wallet, after ->
                showAdministrators = false
                onPrepare(FamilyAction.RemoveAdministrator, mapOf("member" to wallet, "currentThreshold" to state.approvalThreshold.toString(),
                    "newThreshold" to after.toString()))
            },
            onChangeThreshold = { after ->
                showAdministrators = false
                onPrepare(FamilyAction.SetApprovalThreshold, mapOf("currentThreshold" to state.approvalThreshold.toString(),
                    "newThreshold" to after.toString()))
            },
        )
    }

    if (showReferenceCurrencies) {
        ReferenceCurrencyDialog(
            selected = state.referenceCurrency,
            available = state.priceSnapshot?.fiatPrices?.keys.orEmpty(),
            onSelect = { code -> onReferenceCurrency(code); showReferenceCurrencies = false },
            onClose = { showReferenceCurrencies = false },
        )
    }

    input?.takeUnless { it == Input.Budget && !budgetDraftAvailable }?.let { type ->
        AlertDialog(
            onDismissRequest = { input = null },
            title = { Text(when (type) { Input.Wallet -> "Wallet"; Input.Budget -> "Monthly budget"; Input.Code -> "Open QR code"; Input.Request -> "Payment request QR" }) },
            text = {
                if (type == Input.Wallet) {
                    WalletDetails(
                        state, onCurrency = { input = null; showReferenceCurrencies = true },
                        onSwitchWallet = { onSwitchWallet(it); input = null }, onRefresh = onRefreshWalletFunds,
                    )
                } else {
                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(), value = field, onValueChange = { field = it }, singleLine = true,
                        label = { Text(when (type) { Input.Budget -> "Budget in USDC"; Input.Request -> "Amount in USDC"; else -> "Paste QR contents" }) },
                        supportingText = if (type == Input.Budget) {
                            {
                                Text(if (state.family == null) "Saved on this device."
                                else "Anyone with the family vault address can read the shared plan. Your wallet signs the update.")
                            }
                        } else null,
                    )
                }
            },
            dismissButton = { TextButton(onClick = { input = null }) { Text("Close") } },
            confirmButton = {
                Button(
                    enabled = type == Input.Wallet || field.isNotBlank(),
                    onClick = {
                        input = null
                        when (type) {
                            Input.Wallet -> if (state.address == null) onConnect() else onDisconnect()
                            Input.Budget -> onBudget(field, budgetDraftRevision)
                            Input.Code -> onOpenCode(field)
                            Input.Request -> runCatching {
                                val wallet = requireNotNull(state.address)
                                FamilyLink(FamilyLink.Kind.Pay, wallet, field).encode()
                            }.onSuccess { qr = it }.onFailure { input = Input.Request }
                        }
                    },
                ) {
                    Text(when (type) {
                        Input.Wallet -> if (state.address == null) "Connect" else "Disconnect"
                        Input.Budget -> if (state.family == null) "Save" else "Sign and save"
                        Input.Code -> "Open code"
                        Input.Request -> "Show QR"
                    })
                }
            },
        )
    }

    qr?.let { code ->
        val link = FamilyLink.decode(code)
        val title = when (link.kind) {
            FamilyLink.Kind.Member -> if (link.targetFamily == null) "My wallet QR" else "Wallet for family invitation"
            FamilyLink.Kind.Family -> "Family invitation QR"
            FamilyLink.Kind.Pay -> "Payment request QR"
        }
        QrCodeDialog(title, code) { qr = null }
    }

    if (action == FamilyAction.Repay) {
        RepaymentDialog(state.debt, state.creditUsdc, onRefresh,
            onFund = { openAction(FamilyAction.Fund, "credit") }, onDismiss = { action = null }) { amount ->
            action = null
            onPrepare(FamilyAction.Repay, mapOf("amount" to amount))
        }
    }
    if (action == FamilyAction.Move && state.admin) {
        val balance = when (vault) {
            "savings" -> state.savings
            "credit" -> state.creditUsdc
            else -> state.spending
        }
        VaultTransferDialog(vault, balance, moveDestination, seedAmount, onDismiss = { action = null }) { amount, destination ->
            action = null
            onPrepare(FamilyAction.Move, mapOf("amount" to amount, "vault" to vault, "toVault" to destination))
        }
    }
    action?.takeUnless { it == FamilyAction.Repay || it == FamilyAction.Move ||
        (it == FamilyAction.Pay && state.review?.action == FamilyAction.Pay) }?.let { kind ->
        val allowancePayment = kind == FamilyAction.Pay && !state.admin && !approvalOnly
        ActionDialog(kind, vault, seedAddress, seedAmount, onDismiss = { action = null }, approvalOnly = approvalOnly, merchantNote = merchantNote,
            invitationFamily = invitationFamily,
            initialLimit = seedLimit, initialRecipients = seedRecipients, initialPeriod = seedPeriod, currentLimits = state.limits,
            allowanceFailure = state.allowancePaymentFailure.takeIf { allowancePayment },
            checkingAllowance = allowancePayment && state.isLoading,
            withdrawableSol = if (kind == FamilyAction.WithdrawSol) {
                val spendingSol = if (state.liquidSol != null && state.savingsSol != null && state.creditSol != null) {
                    (state.liquidSol - state.savingsSol - state.creditSol).max(BigInteger.ZERO)
                } else null
                mapOf("spending" to spendingSol, "savings" to state.savingsSol, "credit" to state.creditSol)
            } else emptyMap(),
            onRequestApproval = if (allowancePayment) ({ values ->
                action = null
                onRequestApproval(values)
            }) else null,
        ) { values ->
            if (!allowancePayment) action = null
            if (approvalOnly) onRequestApproval(values) else onPrepare(kind, values)
        }
    }

    selectedSentRequest?.let { entry ->
        LaunchedEffect(entry.id) { onCheckSentPayment(entry.id) }
        SentPaymentRequestDialog(
            entry, state.sentPaymentCheck, state.isLoading,
            onRefresh = { onCheckSentPayment(entry.id) },
            onShare = { selectedSentRequestId = null; onShareSentPayment(entry.id) },
            onRetryDelivery = { onRetryPaymentDelivery(entry.id) },
            onWithdraw = { onWithdrawSentPayment(entry.id) },
            onClose = { selectedSentRequestId = null },
        )
    }
    state.approvalToShare?.let { code -> QrCodeDialog("Payment approval request", code, onDismissApprovals) }

    state.review?.let { review ->
        val referencePrice = review.intent.amount?.takeIf {
            state.referenceCurrency != DefaultReferenceCurrency && review.action in setOf(FamilyAction.Pay, FamilyAction.DirectPay)
        }?.let { state.priceSnapshot?.valueOfUsdc(it, state.referenceCurrency) }
        AlertDialog(
            onDismissRequest = { if (!state.isLoading) onCancelReview() }, title = { Text("Review transaction") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(review.description)
                    referencePrice?.let {
                        val source = if (state.priceSnapshot?.stale == true) "saved mainnet prices" else "mainnet prices"
                        Text("≈ ${referenceMoneyFormatter(state.referenceCurrency).format(it)} ${state.referenceCurrency} at $source")
                        CoinGeckoAttribution()
                    }
                    Text("Solana Devnet · simulation passed", color = colors.primary)
                    Text("Family ${review.family}", style = MaterialTheme.typography.bodySmall)
                    Text("Fee payer ${review.wallet}", style = MaterialTheme.typography.bodySmall)
                    Text("Network fee ${formatAmount(review.fee, SolDecimals, 0)} SOL", style = MaterialTheme.typography.bodySmall)
                    val payerChange = review.feePayerLamportChange
                    if (payerChange == null) Text("Account rent and program fees may also apply.", style = MaterialTheme.typography.bodySmall)
                    else if (payerChange != -review.fee) {
                        val amount = formatAmount(payerChange.abs(), SolDecimals, 0)
                        val changeLabel = when (payerChange.signum()) {
                            -1 -> "Estimated wallet debit $amount SOL"
                            1 -> "Estimated wallet credit $amount SOL"
                            else -> "Estimated wallet SOL change 0 SOL"
                        }
                        Text(changeLabel, style = MaterialTheme.typography.labelLarge)
                        Text("Includes the SOL transfers, fees and account rent in this simulation.", style = MaterialTheme.typography.bodySmall)
                    }
                    if (review.proposalIndex != null) Text("The approved proposal will have a separate execution review.")
                }
            },
            dismissButton = { TextButton(onClick = onCancelReview, enabled = !state.isLoading) { Text("Cancel") } },
            confirmButton = { Button(onClick = onApprove, enabled = !state.isLoading) { Text("Sign with wallet") } },
        )
    }
}

@Composable
private fun SavingsHistory(
    earnings: SavingsEarnings?, sharePercent: Int?, isLoading: Boolean, onRefresh: () -> Unit, onShare: () -> Unit,
) {
    val openUri = LocalUriHandler.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Panel {
        Text("Earnings", style = MaterialTheme.typography.titleLarge)
        when {
            earnings == null -> Text("Checking savings history…", color = muted)
            !earnings.complete -> Text("Savings history could not be verified. Refresh before sharing earnings.", color = muted)
            else -> {
                Metric("Net realized earnings", earnings.realized?.let(::usdc) ?: "—")
                earnings.shared?.let { Metric("Earnings moved to Spending", usdc(it)) }
                Metric("Redeemed earnings available to share", earnings.available?.let(::usdc) ?: "—")
                Metric("Principal still supplied", earnings.principal?.let(::usdc) ?: "—")
                if (earnings.receipts.isEmpty()) Text("Supply or redeem USDC to start your savings history.", color = muted)
            }
        }
        if (sharePercent != null) Text("Saved split · $sharePercent%", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val available = earnings?.available?.takeIf { earnings.complete }
            FilledTonalButton(onClick = onShare, enabled = !isLoading && available != null && available.signum() > 0) {
                Text("Share earnings")
            }
            OutlinedButton(onClick = onRefresh, enabled = !isLoading) { Text("Refresh history") }
        }
        if (earnings != null) earnings.receipts.forEach { receipt ->
            TextButton(onClick = { openUri.openUri("https://explorer.solana.com/tx/${receipt.signature}?cluster=devnet") }) {
                Column(Modifier.fillMaxWidth()) {
                    val action = when (receipt.kind) {
                        "supply" -> "Supplied"
                        "redeem" -> "Redeemed"
                        else -> "Shared"
                    }
                    Text("$action ${usdc(receipt.amount)}")
                    val details = listOfNotNull(
                        receipt.earnings?.let { "Realized ${usdc(it)}" },
                        receipt.timestampSeconds?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it * 1_000)) },
                    )
                    if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = muted)
                }
            }
        }
    }
}

@Composable
private fun MemberHome(
    limits: List<SpendingLimit>, chainTime: Long, loading: Boolean, payments: List<FamilyReceipt>, sentRequestCount: Int,
    prices: MarketPrices?, currencyCode: String, onCurrency: () -> Unit,
    onScan: () -> Unit, onRequest: () -> Unit, onOpenFamily: () -> Unit, onActivity: () -> Unit, onRefresh: () -> Unit,
    onReceipt: (String) -> Unit,
) {
    Card(shape = RoundedCornerShape(32.dp), colors = CardDefaults.cardColors(containerColor = forest, contentColor = softWhite)) {
        Box {
            HeroRings()
            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your spending allowance", style = MaterialTheme.typography.titleMedium)
                if (limits.isEmpty()) {
                    Text(if (loading) "Checking family access…" else "No allowance is available for this wallet.",
                        style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onOpenFamily) { Text("Family options") }
                        OutlinedButton(onClick = onRefresh) { Text("Refresh") }
                    }
                } else {
                    limits.forEach { limit ->
                        val available = limit.available(chainTime)
                        Text(usdc(available), style = MaterialTheme.typography.displaySmall)
                        if (currencyCode != DefaultReferenceCurrency) {
                            val local = prices?.valueOfUsdc(available, currencyCode)
                            val freshness = if (prices?.stale == true) " · saved quote" else ""
                            Text(local?.let { "≈ ${referenceMoneyFormatter(currencyCode).format(it)} $currencyCode$freshness" }
                                ?: "$currencyCode reference price unavailable", style = MaterialTheme.typography.bodyMedium)
                        }
                        AllowanceUsage(limit, chainTime, color = lime, trackColor = softWhite.copy(alpha = 0.24f))
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onScan, colors = ButtonDefaults.buttonColors(containerColor = lime, contentColor = forest)) {
                            Text("Scan to pay")
                        }
                        FilledTonalButton(onClick = onRequest) { Text("Request payment") }
                        OutlinedButton(onClick = onOpenFamily,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = softWhite)) { Text("Allowance details") }
                    }
                }
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onCurrency) { Text("Currency · $currencyCode") }
        if (currencyCode != DefaultReferenceCurrency && limits.isNotEmpty() && prices?.forCurrency(currencyCode)?.containsKey("USDC") == true) {
            CoinGeckoAttribution()
        }
    }
    if (sentRequestCount > 0) OutlinedButton(onClick = onActivity) { Text("Sent requests · $sentRequestCount") }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Section("Recent payments")
            TextButton(onClick = onActivity) { Text("View activity") }
        }
        if (payments.isEmpty()) Panel { Text("No confirmed family payments yet.") }
        payments.forEach { receipt -> ReceiptRow(receipt, receipt.member) { onReceipt(receipt.id) } }
    }
}

@Composable
private fun AllowanceFundingPanel(
    funding: AllowanceFunding?, refreshing: Boolean, canFund: Boolean, onFund: (BigInteger) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Panel {
        Text("Allowance funding", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        when {
            funding == null -> Text(if (refreshing) "Checking allowance funding…" else "Allowance funding is unavailable.",
                color = colors.onSurfaceVariant)
            funding.authorized.signum() == 0 -> Text("No remaining allowance.", color = colors.onSurfaceVariant)
            else -> {
                Text("${formatAmount(funding.covered)} of ${usdc(funding.authorized)} funded")
                LinearProgressIndicator(
                    progress = { (funding.covered.toDouble() / funding.authorized.toDouble()).toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("All allowances draw from the same Spending vault.", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                if (funding.shortfall.signum() > 0) {
                    Text("${usdc(funding.shortfall)} needed", color = colors.error)
                    if (funding.authorized <= MaxTokenAmount) {
                        FilledTonalButton(onClick = { onFund(funding.shortfall) }, enabled = canFund) { Text("Fund shortfall") }
                    } else {
                        Text("The allowances exceed the vault’s maximum USDC balance.", color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun AllowanceUsage(
    limit: SpendingLimit, chainTime: Long,
    color: Color = MaterialTheme.colorScheme.primary, trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    val used = (limit.amount - limit.available(chainTime)).coerceIn(BigInteger.ZERO, limit.amount)
    val fraction = if (limit.amount.signum() > 0) (used.toDouble() / limit.amount.toDouble()).toFloat() else 0f
    val refill = limit.nextRefill(chainTime)
    val timing = when {
        limit.period == SpendingPeriod.OneTime -> "One-time allowance"
        refill != null -> "Next refill · ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(refill * 1_000))}"
        else -> "Refills every ${limit.period.label.lowercase()}"
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("${formatAmount(used)} of ${usdc(limit.amount)} used", style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator(progress = { fraction }, color = color, trackColor = trackColor, modifier = Modifier.fillMaxWidth())
        Text(timing, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ReceiptRow(receipt: FamilyReceipt, wallet: String?, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onOpen,
        color = colors.surfaceContainer, shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(receipt.title, style = MaterialTheme.typography.titleMedium)
            val detail = receipt.amountText() ?: receipt.signature?.let(::shorten)
            Text(listOfNotNull(receipt.status, detail).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = if (receipt.status in setOf("Failed", "Expired")) colors.error else colors.onSurface)
            val details = listOfNotNull(
                receipt.activityWallet?.let { if (it == wallet) "Your wallet" else "Wallet ${shorten(it)}" },
                receipt.recipient?.let { "To ${shorten(it)}" },
                receipt.timestampSeconds?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it * 1_000)) },
            )
            if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FamilyScaffold(
    pages: List<Page>, activeTab: Page, snackbar: SnackbarHostState, subtitle: String?, walletLabel: String,
    loading: Boolean, onWallet: () -> Unit, onNavigate: (Page) -> Unit,
    content: @Composable (PaddingValues, Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val colors = MaterialTheme.colorScheme
        val type = MaterialTheme.typography
        val appName = stringResource(R.string.app_name)
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val headerTextWidth = with(density) {
            (measurer.measure(appName, type.titleLarge, softWrap = false).size.width +
                measurer.measure(walletLabel, type.labelLarge, softWrap = false).size.width).toDp()
        }
        val longestPageLabel = with(density) {
            pages.maxOf { measurer.measure(it.label, type.labelMedium, softWrap = false).size.width }.toDp()
        }
        val useNavigationRail = maxWidth >= 600.dp && maxHeight >= 480.dp
        val railWidth = if (useNavigationRail) maxOf(80.dp, longestPageLabel + 24.dp) else 0.dp
        // Full header insets, icon, gaps and tonal button padding.
        val compactHeader = headerTextWidth + (36 + 44 + 20 + 48).dp > maxWidth - railWidth
        val navigationLabelWidth = (maxWidth - ((pages.size - 1) * 8).dp) / pages.size - 8.dp
        val useNavigationSheet = !useNavigationRail && longestPageLabel > navigationLabelWidth
        var showNavigation by rememberSaveable(useNavigationSheet) { mutableStateOf(false) }
        Row(Modifier.fillMaxSize()) {
            if (useNavigationRail) NavigationRail(
                modifier = Modifier.widthIn(min = railWidth),
                containerColor = colors.surfaceContainerHigh,
            ) {
                pages.forEach { page ->
                    NavigationRailItem(
                        selected = activeTab == page, onClick = { onNavigate(page) },
                        icon = { PageIcon(page, if (activeTab == page) colors.onSecondaryContainer else colors.onSurfaceVariant) },
                        label = { Text(page.label) },
                        colors = NavigationRailItemDefaults.colors(indicatorColor = colors.secondaryContainer),
                    )
                }
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = colors.surface,
                snackbarHost = { SnackbarHost(snackbar) },
                topBar = {
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (!compactHeader) IconTile(Page.Home, 44)
                        Column(Modifier.weight(1f)) {
                            Text(appName, style = type.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            subtitle?.let {
                                Text(it, style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        FilledTonalButton(onClick = onWallet, enabled = !loading) {
                            Text(if (compactHeader) "Wallet" else walletLabel)
                        }
                    }
                },
                bottomBar = {
                    if (!useNavigationRail) {
                        if (useNavigationSheet) Surface(color = colors.surfaceContainerHigh) {
                            FlowRow(
                                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(activeTab.label, style = type.titleMedium, modifier = Modifier.padding(vertical = 8.dp))
                                TextButton(onClick = { showNavigation = true }) { Text("Navigate") }
                            }
                        } else NavigationBar(containerColor = colors.surfaceContainerHigh) {
                            pages.forEach { page ->
                                NavigationBarItem(
                                    selected = activeTab == page, onClick = { onNavigate(page) },
                                    icon = { PageIcon(page, if (activeTab == page) colors.onSecondaryContainer else colors.onSurfaceVariant) },
                                    label = { Text(page.label) },
                                    colors = NavigationBarItemDefaults.colors(indicatorColor = colors.secondaryContainer),
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                content(padding, useNavigationSheet || compactHeader)
            }
        }
        if (useNavigationSheet && showNavigation) {
            ModalBottomSheet(
                onDismissRequest = { showNavigation = false },
                sheetState = rememberBottomSheetState(
                    initialValue = SheetValue.Hidden,
                    enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
                ),
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    pages.forEach { page ->
                        NavigationDrawerItem(
                            label = { Text(page.label) }, icon = { PageIcon(page, colors.onSurface) }, selected = activeTab == page,
                            onClick = { onNavigate(page); showNavigation = false },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Home(
    state: WalletUiState, budgetSectionModifier: Modifier, onConnect: () -> Unit, onOpenCode: () -> Unit, onCreate: () -> Unit,
    onBudget: () -> Unit, onReserveScenario: () -> Unit, onCurrency: () -> Unit, stackAccountValues: Boolean, navigate: (Page) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val quotes = state.priceSnapshot
    val showAmounts = state.spending != null
    val code = state.referenceCurrency
    val money = remember(code) { referenceMoneyFormatter(code) }
    val marketPrices = quotes?.forCurrency(code).orEmpty()
    val spending = state.spending
    val debt = state.debt
    val holdings = state.reserveHoldings()
    val coverage = if (spending != null && debt != null && state.savings != null && state.creditUsdc != null &&
        state.liquidSol != null && state.collateral != null && state.savingsSupplied != null) {
        calculateCoverage(holdings, marketPrices, debt, spending, state.budget)
    } else null
    val liveCoverage = if (coverage != null && quotes?.stale == false && spending != null && debt != null) {
        if (code == DefaultReferenceCurrency) coverage else calculateCoverage(holdings, quotes.prices, debt, spending, state.budget)
    } else null
    Card(shape = RoundedCornerShape(32.dp), colors = CardDefaults.cardColors(containerColor = forest, contentColor = softWhite)) {
        Box {
            HeroRings()
            Column(
                Modifier.fillMaxWidth().padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FlowRow(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Estimated net assets", style = MaterialTheme.typography.labelLarge)
                    Surface(color = Color(0xFF466F55), contentColor = softWhite, shape = RoundedCornerShape(24.dp)) {
                        Text("Devnet", Modifier.padding(horizontal = 12.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium)
                    }
                }
                val value = coverage?.netValue?.takeIf { marketPrices.isNotEmpty() }
                Text(value?.let(money::format) ?: "—", style = MaterialTheme.typography.displayMedium)
                Text(
                    if (showAmounts) "Test assets · $code mainnet reference prices" else "Your household’s shared financial account",
                    color = Color(0xFFE3EDDA), style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.size(5.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = if (state.address == null) onConnect else if (state.family == null) onCreate else onOpenCode,
                        colors = ButtonDefaults.buttonColors(containerColor = lime, contentColor = forest),
                    ) { Text(if (state.address == null) "Connect wallet" else if (state.family == null) "Create family" else "Open family code") }
                    if (state.address != null && state.family == null) {
                        FilledTonalButton(onClick = onOpenCode) { Text("Join family") }
                    }
                }
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onCurrency) { Text("Currency · $code") }
        if (marketPrices.isNotEmpty()) CoinGeckoAttribution()
    }

    val requestCount = state.paymentRequests.count { it.approval.expires > System.currentTimeMillis() / 1000 }
    if (state.admin && requestCount > 0) OutlinedButton(onClick = { navigate(Page.Family) }) {
        Text("Payment requests · $requestCount")
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Section("Family accounts")
        FamilyAccountRow(Page.Family, "Spending", "Family allowances", state.spending?.let(::usdc), true, false, stackAccountValues, navigate)
        val realized = state.earnings?.realized?.takeIf { state.admin && state.earnings.complete }
        FamilyAccountRow(Page.Earn, "Savings", realized?.let { "${usdc(it)} realized" } ?: "Kamino Lend",
            state.savings?.let { usdc(it + (state.savingsSupplied ?: BigInteger.ZERO)) }, false, false, stackAccountValues, navigate)
        FamilyAccountRow(Page.Credit, "Credit", "SOL-backed USDC", state.debt?.let(::usdc), false, true, stackAccountValues, navigate)
    }

    Column(budgetSectionModifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            Section("Household budget")
            TextButton(onClick = onBudget) { Text("Edit budget") }
        }
        Panel {
            val spent = state.monthlySpending?.spend
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                maxItemsInEachRow = if (stackAccountValues) 1 else 2) {
                Metric("Spent this month", spent?.let(::usdc) ?: "—", Modifier.weight(1f))
                Metric(if (state.budgetRevision > 0) "Shared monthly plan" else "Monthly plan",
                    usdc(state.budget, minDecimals = 0), Modifier.weight(1f))
            }
            if (spent != null) {
                val progress = (spent.toDouble() / state.budget.toDouble()).toFloat().coerceIn(0f, 1f)
                val remaining = state.budget - spent
                val planColor = if (remaining.signum() < 0) colors.error else colors.primary
                LinearProgressIndicator(progress = { progress }, color = planColor,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)))
                Text(
                    if (remaining.signum() < 0) "${usdc(-remaining)} over the plan"
                    else "${usdc(remaining)} left in the plan",
                    style = MaterialTheme.typography.bodyMedium, color = if (remaining.signum() < 0) colors.error else colors.onSurface,
                )
                val fundingGap = spending?.let { remaining - it }?.takeIf { it.signum() > 0 }
                if (fundingGap != null) {
                    Text("${usdc(fundingGap)} still needed in Spending", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (liveCoverage?.canCover(remaining) == true) Text("Estimated reserves cover the rest of this month’s plan.",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                Text("Confirmed payments · Calendar month in UTC", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            } else if (state.family != null) {
                Text(if (state.monthlySpendingLoading) "Checking confirmed payments…" else "Monthly spending is unavailable",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Text(
                coverage?.months?.let { "Reserve coverage · ≈ $it mo." } ?: "Reserve coverage · —",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            )
            if (liveCoverage?.canCover(state.budget) == false) Text("Net reserves cover less than a full month.",
                style = MaterialTheme.typography.bodySmall, color = colors.error)
            if (state.admin) FilledTonalButton(onClick = onReserveScenario) { Text("Test reserve coverage") }
            val time = quotes?.asOf?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) }
            val freshness = if (marketPrices.isEmpty()) "$code reference prices unavailable"
                else if (quotes?.stale == true) "$code saved quotes" else "$code reference prices"
            Text(listOfNotNull(freshness, time?.takeIf { marketPrices.isNotEmpty() }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun BoxScope.HeroRings() {
    Canvas(Modifier.align(Alignment.CenterEnd).size(165.dp)) {
        val center = Offset(size.width * 1.12f, size.height * .7f)
        drawCircle(Color(0xFF305E45), size.width * .55f, center, style = Stroke(18.dp.toPx()))
        drawCircle(Color(0xFF577D5D), size.width * .33f, center, style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
private fun FamilyAccountRow(
    page: Page, title: String, detail: String, value: String?, first: Boolean, last: Boolean, stackValue: Boolean, onClick: (Page) -> Unit,
) {
    val top = if (first) 24.dp else 7.dp
    val bottom = if (last) 24.dp else 7.dp
    Surface(
        modifier = Modifier.fillMaxWidth(), onClick = { onClick(page) },
        shape = RoundedCornerShape(top, top, bottom, bottom),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.padding(horizontal = 13.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IconTile(page)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (stackValue && value != null) Text(value, style = MaterialTheme.typography.labelLarge)
            }
            if (!stackValue && value != null) Text(value, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun IconTile(page: Page, size: Int = 43) {
    val colors = MaterialTheme.colorScheme
    val credit = page == Page.Credit
    Box(
        Modifier.size(size.dp).background(if (credit) colors.tertiaryContainer else colors.secondaryContainer, RoundedCornerShape(15.dp)),
        contentAlignment = Alignment.Center,
    ) { PageIcon(page, if (credit) colors.onTertiaryContainer else colors.onSecondaryContainer) }
}

@Composable
private fun PageIcon(page: Page, tint: Color) {
    Canvas(Modifier.size(23.dp)) {
        val scale = size.width / 24f
        val stroke = 1.8f * scale
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(tint, Offset(x1 * scale, y1 * scale), Offset(x2 * scale, y2 * scale), stroke, StrokeCap.Round)
        fun circle(x: Float, y: Float, radius: Float) = drawCircle(tint, radius * scale, Offset(x * scale, y * scale), style = Stroke(stroke))
        when (page) {
            Page.Home -> {
                val path = Path().apply {
                    moveTo(3f * scale, 10f * scale); lineTo(12f * scale, 3f * scale); lineTo(21f * scale, 10f * scale)
                    lineTo(21f * scale, 20f * scale); lineTo(3f * scale, 20f * scale); close()
                }
                drawPath(path, tint, style = Stroke(stroke))
                line(10f, 20f, 10f, 14f); line(10f, 14f, 14f, 14f); line(14f, 14f, 14f, 20f)
            }
            Page.Earn -> {
                drawOval(tint, Offset(3f * scale, 5f * scale), Size(9f * scale, 7f * scale), style = Stroke(stroke))
                drawOval(tint, Offset(12f * scale, 3f * scale), Size(9f * scale, 7f * scale), style = Stroke(stroke))
                line(12f, 9f, 12f, 21f); line(8f, 21f, 16f, 21f)
            }
            Page.Credit -> {
                line(3f, 19f, 3f, 5f); line(3f, 19f, 22f, 19f)
                line(6f, 15f, 11f, 11f); line(11f, 11f, 15f, 13f); line(15f, 13f, 21f, 6f)
            }
            Page.Family -> {
                circle(10f, 7f, 3.2f); circle(18f, 8f, 2.3f)
                drawArc(tint, 180f, 180f, false, Offset(3f * scale, 12f * scale), Size(14f * scale, 13f * scale), style = Stroke(stroke))
                drawArc(tint, 220f, 140f, false, Offset(13f * scale, 13f * scale), Size(9f * scale, 10f * scale), style = Stroke(stroke))
            }
            Page.Activity -> {
                drawRoundRect(tint, Offset(5f * scale, 3f * scale), Size(14f * scale, 18f * scale), CornerRadius(2f * scale), style = Stroke(stroke))
                line(8f, 8f, 16f, 8f); line(8f, 12f, 16f, 12f); line(8f, 16f, 13f, 16f)
            }
        }
    }
}

@Composable
private fun Title(title: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Section(name: String) {
    Text(name, Modifier.semantics { heading() }.padding(vertical = 7.dp), style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun Panel(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
internal fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    }
}

internal fun shorten(value: String) = "${value.take(5)}…${value.takeLast(4)}"
internal fun usdc(value: BigInteger, minDecimals: Int = 2) =
    "${formatAmount(value, minimumDecimals = minDecimals)} USDC"

internal fun percent(value: Double) = NumberFormat.getPercentInstance(Locale.US).apply {
    maximumFractionDigits = 2
}.format(value)

@Composable
private fun StressTest(state: WalletUiState, onMarketHistory: () -> Unit) {
    val quotes = state.priceSnapshot
    val history = state.solHistory
    var preset by rememberSaveable(state.family) { mutableStateOf(30) }
    val drawdown = if (preset == 0) history?.drawdown ?: BigDecimal("0.30") else preset.toBigDecimal().movePointLeft(2)
    val collateral = state.collateral?.toBigDecimal(9) ?: BigDecimal.ZERO
    val debt = state.debt?.toBigDecimal(6) ?: BigDecimal.ZERO
    val threshold = state.market?.optDouble("liquidationLtv")?.takeIf(Double::isFinite)?.toBigDecimal() ?: BigDecimal.ZERO
    val factor = state.market?.optDouble("borrowFactor")?.takeIf(Double::isFinite)?.toBigDecimal() ?: BigDecimal.ZERO
    val scenario = estimateCreditScenario(
        collateral, debt, quotes?.prices?.get("SOL") ?: BigDecimal.ZERO, quotes?.prices?.get("USDC") ?: BigDecimal.ZERO,
        threshold, factor, drawdown,
    )
    val usd = remember { referenceMoneyFormatter(DefaultReferenceCurrency) }
    val code = state.referenceCurrency
    val currency = remember(code) { referenceMoneyFormatter(code) }
    fun display(value: BigDecimal): String = quotes?.displayUsdIn(value, code)?.let(currency::format) ?: "—"
    val colors = MaterialTheme.colorScheme
    Panel {
        Text("SOL price stress test", style = MaterialTheme.typography.titleMedium)
        if (history != null) {
            val dates = DateFormat.getDateInstance(DateFormat.MEDIUM)
            val percentDecline = percent(history.drawdown.negate().toDouble())
            Metric("Largest SOL decline in 30 days", percentDecline)
            if (history.drawdown.signum() > 0) {
                Text("${dates.format(Date(history.peak.at))} · ${usd.format(history.peak.usd)} → " +
                    "${dates.format(Date(history.trough.at))} · ${usd.format(history.trough.usd)}",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            SolHistoryChart(history)
            Text("${if (history.stale) "Saved history" else "Mainnet history"} · USD · through ${dates.format(Date(history.asOf))}",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        } else {
            Text(if (state.historyLoading) "Loading SOL price history…" else "SOL price history is temporarily unavailable.",
                color = colors.onSurfaceVariant)
            if (!state.historyLoading && state.family == null) {
                OutlinedButton(onClick = onMarketHistory) { Text("Retry history") }
            }
        }
        if (scenario != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(10, 30, 50).forEach { value ->
                    FilterChip(selected = preset == value || (preset == 0 && history == null && value == 30),
                        onClick = { preset = value }, label = { Text("−$value%") })
                }
                if (history != null && history.drawdown.signum() > 0) {
                    FilterChip(selected = preset == 0, onClick = { preset = 0 }, label = { Text("Largest 30-day decline") })
                }
            }
            Metric("Collateral after shock", display(scenario.collateralUsd))
            Metric("Estimated liquidation buffer", display(scenario.liquidationBufferUsd))
            Text("Risk-adjusted LTV after shock · ${percent(scenario.adjustedLtv.toDouble())}",
                style = MaterialTheme.typography.bodyMedium)
            scenario.estimatedLiquidationSolUsd?.let {
                Text("Estimated liquidation price · ${display(it)} per SOL", style = MaterialTheme.typography.bodyMedium)
            }
            if (quotes?.stale == true) Text("Using saved market prices.", color = colors.onSurfaceVariant)
            val reference = if (quotes?.displayUsdIn(BigDecimal.ONE, code) == null) "$code reference prices unavailable."
                else "Estimates use $code mainnet reference prices."
            Text("$reference Kamino uses its own oracle for liquidation.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        } else if (state.family == null) {
            Text("Create or join a family to apply these scenarios to a credit position.", color = colors.onSurfaceVariant)
        } else if (collateral.signum() == 0) {
            Text("Add SOL collateral to apply a price decline to your position.", color = colors.onSurfaceVariant)
        } else {
            Text("Refresh market prices and the Kamino position to run a scenario.", color = colors.onSurfaceVariant)
        }
        CoinGeckoAttribution()
    }
}

@Composable
private fun SolHistoryChart(history: SolHistory) {
    val lineColor = MaterialTheme.colorScheme.primary
    val drawdownColor = MaterialTheme.colorScheme.error
    Canvas(Modifier.fillMaxWidth().size(height = 92.dp, width = 280.dp)
        .semantics { contentDescription = "SOL price chart for the last 30 days" }) {
        val start = history.samples.first().at
        val duration = (history.samples.last().at - start).coerceAtLeast(1)
        val min = history.samples.minOf { it.usd.toDouble() }
        val span = history.samples.maxOf { it.usd.toDouble() } - min
        val padding = 5.dp.toPx()
        fun offset(at: Long, price: Double): Offset {
            val relativePrice = if (span > 0) (price - min) / span else 0.5
            return Offset(padding + ((at - start).toDouble() / duration).toFloat() * (size.width - 2 * padding),
                padding + (1 - relativePrice.toFloat()) * (size.height - 2 * padding))
        }
        val path = Path()
        history.samples.forEachIndexed { index, sample ->
            val point = offset(sample.at, sample.usd.toDouble())
            if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        drawPath(path, lineColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        if (history.drawdown.signum() > 0) {
            drawCircle(drawdownColor, 3.dp.toPx(), offset(history.peak.at, history.peak.usd.toDouble()))
            drawCircle(drawdownColor, 3.dp.toPx(), offset(history.trough.at, history.trough.usd.toDouble()))
        }
    }
}

@Composable
private fun ActionDialog(
    action: FamilyAction,
    vault: String,
    initialAddress: String,
    initialAmount: String,
    onDismiss: () -> Unit,
    approvalOnly: Boolean,
    merchantNote: String?,
    invitationFamily: String?,
    initialLimit: String?,
    initialRecipients: String,
    initialPeriod: SpendingPeriod,
    currentLimits: List<SpendingLimit>,
    withdrawableSol: Map<String, BigInteger?>,
    allowanceFailure: AllowancePaymentFailure?,
    checkingAllowance: Boolean,
    onRequestApproval: ((Map<String, String>) -> Unit)? = null,
    onSubmit: (Map<String, String>) -> Unit,
) {
    var amount by rememberSaveable(action, initialAmount) { mutableStateOf(initialAmount) }
    var address by rememberSaveable(action, initialAddress) { mutableStateOf(initialAddress) }
    var recipients by rememberSaveable(action, initialRecipients) { mutableStateOf(initialRecipients) }
    var period by rememberSaveable(action, initialPeriod) { mutableStateOf(initialPeriod) }
    var sourceVault by rememberSaveable(action, vault) { mutableStateOf(vault) }
    var creditRequested by rememberSaveable(action, initialAddress, initialAmount) { mutableStateOf(false) }
    val payment = action in setOf(FamilyAction.Pay, FamilyAction.DirectPay, FamilyAction.WithdrawSol)
    val isLimit = action == FamilyAction.Limit
    val isAdministrator = action == FamilyAction.AddAdministrator
    val nativeSol = action in setOf(FamilyAction.FundSol, FamilyAction.Collateralize, FamilyAction.Release, FamilyAction.WithdrawSol)
    val funding = action == FamilyAction.Fund || action == FamilyAction.FundSol
    val supportsAll = action == FamilyAction.Redeem || action == FamilyAction.Release
    val memberLimits = if (isLimit) currentLimits.filter { it.member == address.trim() } else emptyList()
    val replacedLimit = initialLimit ?: memberLimits.singleOrNull()?.address
    val ambiguousLimit = initialLimit == null && memberLimits.size > 1
    val currentFailure = allowanceFailure?.takeIf { it.recipient == address.trim() && it.amount == amount.trim() }
    AlertDialog(
        onDismissRequest = { if (!checkingAllowance) onDismiss() },
        title = { Text(when {
            approvalOnly -> "Request administrator payment"
            initialLimit != null -> "Edit allowance"
            funding -> "Add ${if (nativeSol) "SOL" else "USDC"} to ${vault.replaceFirstChar(Char::uppercase)}"
            else -> action.title
        }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                merchantNote?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                invitationFamily?.let { Text("Family vault ${shorten(it)}", style = MaterialTheme.typography.bodyMedium) }
                if (payment || isLimit || isAdministrator) OutlinedTextField(address, { address = it },
                    label = { Text(if (isAdministrator) "Co-admin wallet" else if (isLimit) "Member wallet" else "Recipient wallet") },
                    singleLine = true, readOnly = checkingAllowance || merchantNote != null || initialLimit != null || invitationFamily != null)
                if (isLimit) {
                    OutlinedTextField(recipients, { recipients = it }, label = { Text("Approved recipient wallets") },
                        supportingText = { Text("Separate addresses with a comma.") })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SpendingPeriod.entries.forEach { item ->
                            FilterChip(selected = item == period, onClick = { period = item }, label = { Text(item.label) })
                        }
                    }
                    if (ambiguousLimit) Text("Open the specific allowance from the Family page to edit it.")
                    if (replacedLimit != null) Text("The replacement starts with the full amount when it takes effect.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!isAdministrator) OutlinedTextField(amount, { amount = it }, label = { Text(if (nativeSol) "Amount in SOL" else "Amount in USDC") },
                    singleLine = true, readOnly = checkingAllowance || (merchantNote != null && initialAmount.isNotEmpty()))
                if (checkingAllowance) Text("Checking allowance…", style = MaterialTheme.typography.bodySmall)
                currentFailure?.let {
                    Text(it.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
                }
                if (action == FamilyAction.WithdrawSol) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        withdrawableSol.keys.forEach { source ->
                            FilterChip(selected = source == sourceVault, onClick = { sourceVault = source; amount = "" },
                                label = { Text(source.replaceFirstChar(Char::uppercase)) })
                        }
                    }
                    withdrawableSol[sourceVault]?.takeIf { it.signum() > 0 }?.let { available ->
                        TextButton(onClick = { amount = available.toBigDecimal(SolDecimals).stripTrailingZeros().toPlainString() }) {
                            Text("Use available SOL")
                        }
                    }
                }
                if (supportsAll) TextButton(onClick = { amount = "all" }) { Text("Use full position") }
                if (approvalOnly || onRequestApproval != null) {
                    Text("If you request an administrator payment, your wallet address appears in Kinrill’s public Devnet activity when the request is paid.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (approvalOnly || onRequestApproval != null && currentFailure != null) {
                    Row(Modifier.fillMaxWidth().toggleable(creditRequested, enabled = !checkingAllowance, role = Role.Checkbox,
                        onValueChange = { creditRequested = it }), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = creditRequested, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                        Column {
                            Text("Ask to use family credit", style = MaterialTheme.typography.bodyMedium)
                            Text("Administrators decide whether to borrow USDC.", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (onRequestApproval != null) OutlinedButton(enabled = !checkingAllowance && address.isNotBlank() && amount.isNotBlank(),
                    onClick = {
                        onRequestApproval(buildMap {
                            put("amount", amount)
                            put("recipient", address)
                            if (creditRequested && currentFailure != null) put("creditRequested", "true")
                        })
                    }) { Text("Request administrator payment") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !checkingAllowance) { Text("Cancel") } },
        confirmButton = {
            Button(enabled = !checkingAllowance && (isAdministrator || amount.isNotBlank()) && (!(payment || isLimit || isAdministrator) || address.isNotBlank()) &&
                (!isLimit || recipients.isNotBlank()) && !ambiguousLimit,
                onClick = { onSubmit(buildMap {
                    if (!isAdministrator) put("amount", amount)
                    if (payment) put("recipient", address)
                    if (approvalOnly && creditRequested) put("creditRequested", "true")
                    if (isAdministrator) put("member", address)
                    if (isLimit) {
                        put("member", address)
                        put("recipients", recipients)
                        put("period", period.name)
                        replacedLimit?.let { put("limit", it) }
                        invitationFamily?.let { put("family", it) }
                    }
                    if (action in setOf(FamilyAction.Fund, FamilyAction.FundSol, FamilyAction.WithdrawSol)) put("vault", sourceVault)
                }) }) { Text(if (approvalOnly) "Sign and send" else "Review") }
        },
    )
}
