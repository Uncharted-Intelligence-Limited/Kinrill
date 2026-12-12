package com.uncharted.kinrill.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uncharted.kinrill.R
import com.uncharted.kinrill.WalletUiState
import com.uncharted.kinrill.data.DefaultReferenceCurrency
import com.uncharted.kinrill.data.MarketPrices
import com.uncharted.kinrill.data.referenceMoneyFormatter
import com.uncharted.kinrill.domain.AllowanceFunding
import com.uncharted.kinrill.domain.AllowancePaymentFailure
import com.uncharted.kinrill.domain.FamilyAction
import com.uncharted.kinrill.domain.FamilyAlertPage
import com.uncharted.kinrill.domain.FamilyLink
import com.uncharted.kinrill.domain.FamilyReceipt
import com.uncharted.kinrill.domain.MaxTokenAmount
import com.uncharted.kinrill.domain.SavingsEarnings
import com.uncharted.kinrill.domain.SolDecimals
import com.uncharted.kinrill.domain.SpendingLimit
import com.uncharted.kinrill.domain.SpendingPeriod
import com.uncharted.kinrill.domain.UsdcDecimals
import com.uncharted.kinrill.domain.allowanceFunding
import com.uncharted.kinrill.domain.calculateCoverage
import com.uncharted.kinrill.domain.estimateBorrowInterest
import com.uncharted.kinrill.domain.estimateCreditScenario
import com.uncharted.kinrill.domain.formatAmount
import com.uncharted.kinrill.ui.theme.LocalKinrillColors
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

private enum class Page(val label: String) {
    Home("Home"), Earn("Earn"), Credit("Credit"), Family("Family"), Activity("Activity")
}

private enum class Input { Wallet, Budget, Code, Request }

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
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
    var fabMenuOpen by rememberSaveable { mutableStateOf(false) }

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val canViewSavingsAndCredit = state.admin || state.family == null
    val pages = remember(canViewSavingsAndCredit) {
        if (canViewSavingsAndCredit) Page.entries else listOf(Page.Home, Page.Family, Page.Activity)
    }
    val activeTab = tab.takeIf { it in pages } ?: Page.Home
    val pagerState = rememberPagerState(
        initialPage = pages.indexOf(activeTab).coerceAtLeast(0),
        pageCount = { pages.size },
    )

    // A role change can remove two pages. Resolve the selected tab before interpreting swipe indices.
    LaunchedEffect(activeTab, pages) {
        if (tab !in pages) tab = Page.Home
        val target = pages.indexOf(activeTab).coerceAtLeast(0)
        if (pagerState.currentPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }
    LaunchedEffect(pages) {
        snapshotFlow { pagerState.settledPage }.drop(1).collect { index ->
            pages.getOrNull(index)?.let { tab = it }
        }
    }

    val homeScroll = rememberScrollState()
    val earnScroll = rememberScrollState()
    val creditScroll = rememberScrollState()
    val familyScroll = rememberScrollState()
    val activityScroll = rememberScrollState()
    fun scrollFor(page: Page): ScrollState = when (page) {
        Page.Home -> homeScroll
        Page.Earn -> earnScroll
        Page.Credit -> creditScroll
        Page.Family -> familyScroll
        Page.Activity -> activityScroll
    }
    val currentScroll = scrollFor(activeTab)
    val isTopScrolled by remember(currentScroll) { derivedStateOf { currentScroll.value > 24 } }
    val showScrolledContext by remember(currentScroll) { derivedStateOf { currentScroll.value > 110 } }

    var dockTucked by remember { mutableStateOf(false) }
    val dockNestedScroll = remember(currentScroll) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -10f && currentScroll.value > 60 && !fabMenuOpen) {
                    dockTucked = true
                } else if (available.y > 8f || currentScroll.value <= 20) {
                    dockTucked = false
                }
                return Offset.Zero
            }
        }
    }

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
    LaunchedEffect(activeTab) {
        dockTucked = false
        fabMenuOpen = false
        if (activeTab == Page.Credit) onMarketHistory()
    }
    LaunchedEffect(activeTab, state.admin, state.family, state.address) {
        if (activeTab == Page.Family && state.admin && state.family != null) onRefreshPaymentInbox()
    }
    LaunchedEffect(state.review) {
        if (state.review?.action == FamilyAction.Pay && action == FamilyAction.Pay && !approvalOnly) action = null
    }
    LaunchedEffect(selectedPaymentRequestId, planningPaymentFunding) {
        if (state.alertPage == null) familyScroll.scrollTo(0)
    }
    LaunchedEffect(state.pendingLink?.retryable) {
        if (state.pendingLink?.retryable == true) currentScroll.scrollTo(0)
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
            snapshotFlow { pagerState.settledPage }.first { it == pages.indexOf(target) }
            withFrameNanos { }
            budgetSection.bringIntoView()
        } else {
            scrollFor(target).scrollTo(0)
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

    // Compute live scrolled context label for the slim top bar
    val quotes = state.priceSnapshot
    val code = state.referenceCurrency
    val money = remember(code) { referenceMoneyFormatter(code) }
    val marketPrices = quotes?.forCurrency(code).orEmpty()
    val holdings = state.reserveHoldings()
    val homeCoverage = if (state.spending != null && state.debt != null && state.savings != null &&
        state.creditUsdc != null && state.liquidSol != null && state.collateral != null && state.savingsSupplied != null) {
        calculateCoverage(holdings, marketPrices, state.debt, state.spending, state.budget)
    } else null
    val scrolledBrand = if (showScrolledContext) {
        when (activeTab) {
            Page.Home -> familyName ?: state.family?.let { "Vault ${shorten(it)}" } ?: stringResource(R.string.app_name)
            Page.Earn -> "Earn"
            Page.Credit -> "Credit"
            Page.Family -> "Family"
            Page.Activity -> "Activity"
        }
    } else null
    val scrolledMetric = if (showScrolledContext) {
        when (activeTab) {
            Page.Home -> if (state.family != null && !state.admin) {
                ownAllowances.firstOrNull()?.let { usdc(it.available(state.chainTime)) }
            } else {
                homeCoverage?.netValue?.takeIf { marketPrices.isNotEmpty() }?.let(money::format)
            }
            Page.Earn -> state.market?.optDouble("supplyApy")?.takeIf(Double::isFinite)?.let { "${percent(it)} APY" }
            Page.Credit -> state.market?.optString("protocolLtv")?.toBigDecimalOrNull()?.let { "${percent(it.toDouble())} LTV" }
            Page.Family -> state.spending?.let(::usdc)
            Page.Activity -> "Devnet"
        }
    } else null

    val fabMenuActions = remember(state.address, state.family, state.admin, state.isLoading) {
        buildList {
            add(FabMenuAction("Scan QR", KinrillIcons.QrCode) { onScanCode() })
            if (state.address != null && state.family == null) {
                add(FabMenuAction("Create family", KinrillIcons.Add) { onPrepare(FamilyAction.Create, emptyMap()) })
            }
            if (state.admin && state.family != null) {
                add(FabMenuAction("Set allowance", KinrillIcons.FamilyFilled) { openAction(FamilyAction.Limit) })
                add(FabMenuAction("Test reserve coverage", KinrillIcons.CreditFilled) { reserveScenario = true })
                add(FabMenuAction("Add funds", KinrillIcons.EarnFilled) { openAction(FamilyAction.Fund) })
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    FamilyScaffold(
        pages = pages,
        activeTab = activeTab,
        snackbar = snackbar,
        subtitle = state.family?.let { familyName ?: "Vault ${shorten(it)}" },
        scrolledBrand = scrolledBrand,
        scrolledMetric = scrolledMetric,
        isScrolled = isTopScrolled,
        dockTucked = dockTucked,
        walletConnected = state.address != null,
        walletLabel = state.address?.let(::shorten) ?: "Wallet",
        loading = state.isLoading,
        canOpenVaults = state.address != null && (state.family != null || state.savedFamilies.isNotEmpty()),
        isMemberRole = state.family != null && !state.admin,
        fabMenuOpen = fabMenuOpen,
        fabMenuActions = fabMenuActions,
        onToggleFabMenu = { fabMenuOpen = it },
        onMemberQuickScan = onScanCode,
        onOpenVaults = { showFamilyVaults = true },
        onWallet = { input = Input.Wallet },
        onNavigate = { target ->
            tab = target
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        },
    ) { padding, stackAccountValues, extraBottomInset ->
        val pullState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = state.isLoading || state.activityLoading,
            onRefresh = {
                onRefresh()
                if (activeTab == Page.Credit) onMarketHistory()
            },
            state = pullState,
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .nestedScroll(dockNestedScroll),
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullState,
                    isRefreshing = state.isLoading || state.activityLoading,
                    modifier = Modifier.align(Alignment.TopCenter),
                    containerColor = colors.primaryContainer,
                    color = colors.primary,
                )
            },
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { pageIndex ->
                val page = pages[pageIndex]
                val pageScroll = scrollFor(page)
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 620.dp)
                            .fillMaxWidth()
                            .verticalScroll(pageScroll)
                            .padding(horizontal = 16.dp)
                            .padding(top = 6.dp, bottom = extraBottomInset + 20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (page == Page.Home && !state.walletFundsLoading && state.walletFunds?.solLamports?.signum() == 0) {
                            ExpressiveCard(
                                containerColor = colors.errorContainer,
                                contentColor = colors.onErrorContainer,
                                cornerRadius = 24.dp,
                            ) {
                                Text("This wallet needs test SOL for fees.", style = MaterialTheme.typography.titleMedium)
                                FilledTonalButton(onClick = { input = Input.Wallet }) { Text("Get test funds") }
                            }
                        }
                        state.pendingLink?.takeIf { page == activeTab }?.let { link ->
                            ExpressiveCard(containerColor = colors.tertiaryContainer, contentColor = colors.onTertiaryContainer) {
                                Text(link.title, style = MaterialTheme.typography.titleMedium)
                                Text(link.detail, color = colors.onTertiaryContainer.copy(alpha = 0.85f))
                                if (link.checking) ExpressiveIndeterminateWavyProgress(color = colors.tertiary)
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
                        when (page) {
                            Page.Home -> if (state.family != null && !state.admin) {
                                MemberHome(
                                    limits = ownAllowances,
                                    chainTime = state.chainTime,
                                    loading = state.familyAccessLoading,
                                    payments = activity.filter { it.member == state.address && it.status == "Confirmed" }.take(3),
                                    sentRequestCount = state.sentPaymentRequests.size,
                                    prices = state.priceSnapshot,
                                    currencyCode = state.referenceCurrency,
                                    scrollState = pageScroll,
                                    onCurrency = { showReferenceCurrencies = true },
                                    onScan = onScanCode,
                                    onRequest = { openAction(FamilyAction.Pay, request = true) },
                                    onOpenFamily = { tab = Page.Family },
                                    onActivity = { tab = Page.Activity },
                                    onRefresh = onRefresh,
                                    onReceipt = { selectedReceiptId = it },
                                )
                            } else {
                                Home(
                                    state = state,
                                    scrollState = pageScroll,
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
                                    onManageVaults = { showFamilyVaults = true },
                                    stackAccountValues = stackAccountValues,
                                    navigate = { tab = it },
                                )
                            }

                            Page.Earn -> EarnPageContent(
                                state = state,
                                scrollState = pageScroll,
                                onConnect = onConnect,
                                onCreate = { onPrepare(FamilyAction.Create, emptyMap()) },
                                onOpenAction = { act, target -> openAction(act, target) },
                                onRefresh = onRefresh,
                                onShareEarnings = { shareEarnings = true },
                                onPlanEarnings = { earningsPlan = true },
                            )

                            Page.Credit -> CreditPageContent(
                                state = state,
                                stackAccountValues = stackAccountValues,
                                onOpenAction = { act, target -> openAction(act, target) },
                                onRefreshAll = { onRefresh(); onMarketHistory() },
                                onMarketHistory = onMarketHistory,
                                onPlanCredit = { creditPlan = true },
                            )

                            Page.Family -> FamilyPageContent(
                                state = state,
                                selectedPayment = selectedPayment,
                                planningPaymentFunding = planningPaymentFunding,
                                pendingProposals = pendingProposals,
                                ownAllowances = ownAllowances,
                                visibleAllowances = visibleAllowances,
                                allowancesByMember = allowancesByMember,
                                onConnect = onConnect,
                                onCreate = { onPrepare(FamilyAction.Create, emptyMap()) },
                                onShowVaults = { showFamilyVaults = true },
                                onScanCode = onScanCode,
                                onOpenCode = { field = ""; input = Input.Code },
                                onOpenAction = { kind, target, amount, limit ->
                                    openAction(kind, target = target, amount = amount, currentLimit = limit)
                                },
                                onShowSettlement = { showSettlement = true },
                                onShowAdministrators = { showAdministrators = true },
                                onShowQr = { qr = it },
                                onOpenPaymentRequest = { selectedPaymentRequestId = it },
                                onBackPaymentRequest = {
                                    if (planningPaymentFunding) planningPaymentFunding = false
                                    else selectedPaymentRequestId = null
                                },
                                onDeclinePaymentRequest = onDeclinePaymentRequest,
                                onRemovePaymentRequest = {
                                    onRemovePaymentRequest(it)
                                    if (selectedPaymentRequestId == it) selectedPaymentRequestId = null
                                },
                                onPlanPaymentFunding = { planningPaymentFunding = true },
                                onPrepare = onPrepare,
                                onTransferForRequest = { source, amount ->
                                    openAction(
                                        FamilyAction.Move, source, destination = "spending",
                                        amount = amount.toBigDecimal(UsdcDecimals).stripTrailingZeros().toPlainString(),
                                    )
                                },
                                onRedeemForRequest = { amount ->
                                    openAction(
                                        FamilyAction.Redeem,
                                        amount = amount.toBigDecimal(UsdcDecimals).stripTrailingZeros().toPlainString(),
                                    )
                                },
                                onBorrowForRequest = { amount ->
                                    openAction(
                                        FamilyAction.Borrow,
                                        amount = amount.toBigDecimal(UsdcDecimals).stripTrailingZeros().toPlainString(),
                                    )
                                },
                                onOpenPaymentInbox = onOpenPaymentInbox,
                                onPaymentRequestAlerts = onPaymentRequestAlerts,
                                onAlerts = onAlerts,
                                onRefresh = onRefresh,
                                onRecipientList = { recipientListAllowance = it },
                                onAllowanceActivity = { allowance ->
                                    activityMember = null
                                    activityAllowance = allowance
                                    tab = Page.Activity
                                },
                                onRevokeMemberAll = { revocationMember = it },
                                onRequestQr = { field = ""; input = Input.Request },
                            )

                            Page.Activity -> ActivityPageContent(
                                state = state,
                                activity = activity,
                                activityReceipts = activityReceipts,
                                activityMember = activityMember,
                                activityAllowance = activityAllowance,
                                onClearFilters = {
                                    activityMember = null
                                    activityAllowance = null
                                },
                                onClearAllowanceFilter = { activityAllowance = null },
                                onSelectMemberFilter = {
                                    activityAllowance = null
                                    activityMember = it
                                },
                                onOpenSentRequest = { selectedSentRequestId = it },
                                onOpenReceipt = { selectedReceiptId = it },
                                onRefresh = onRefresh,
                                onLoadOlderActivity = onLoadOlderActivity,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }
    }

    // ---- Modal Sheets & Confirmations ----

    if (state.walletSetupRequired) WalletSetupDialog(onDismissWalletSetup)
    selectedReceipt?.let { ReceiptDialog(it) { selectedReceiptId = null } }
    visibleAllowances.firstOrNull { it.address == recipientListAllowance }?.let { allowance ->
        KinrillModalSheet(
            title = "Approved recipients",
            subtitle = "On-chain Squads allowlist",
            onDismiss = { recipientListAllowance = null },
            headerTrailing = { TextButton(onClick = { recipientListAllowance = null }) { Text("Done") } },
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val sortedRecipients = allowance.recipients.sorted()
                sortedRecipients.forEachIndexed { idx, recipient ->
                    val pos = when {
                        sortedRecipients.size == 1 -> GroupedPosition.Single
                        idx == 0 -> GroupedPosition.First
                        idx == sortedRecipients.lastIndex -> GroupedPosition.Last
                        else -> GroupedPosition.Middle
                    }
                    GroupedSurfaceCard(position = pos) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SelectionContainer {
                                Text(recipient, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                            if (!state.admin) {
                                FilledTonalButton(onClick = {
                                    recipientListAllowance = null
                                    openAction(FamilyAction.Pay, address = recipient)
                                }) { Text("Pay this wallet") }
                            }
                        }
                    }
                }
            }
        }
    }
    revocationMember?.takeIf { state.admin }?.let { member ->
        val addresses = allowancesByMember[member].orEmpty().map { it.address }.distinct().sorted()
        val shared = state.limits.any { it.address in addresses && it.member != member }
        KinrillModalSheet(
            title = "Revoke wallet allowances",
            onDismiss = { revocationMember = null },
            headerTrailing = { TextButton(onClick = { revocationMember = null }) { Text("Close") } },
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerLowest) {
                    SelectionContainer {
                        Text(member, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
                if (shared) {
                    Text(
                        "This wallet shares an allowance with other wallets. Review each shared allowance individually to see who will lose access.",
                        color = colors.error,
                    )
                } else if (addresses.size < 2) {
                    Text("The wallet’s allowances changed. Close this dialog and review the current allowances.")
                } else {
                    Text("Remove these ${addresses.size} USDC allowances in one Squads proposal.")
                }
                addresses.forEach { address ->
                    SelectionContainer {
                        Text(address, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant)
                    }
                }
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !shared && addresses.size > 1 && !state.isLoading && !state.familyAccessLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                    onClick = {
                        revocationMember = null
                        onPrepare(FamilyAction.Revoke, mapOf("member" to member, "limits" to addresses.joinToString(",")))
                    },
                ) { Text("Review revocation") }
            }
        }
    }
    if (reserveScenario && state.admin) {
        LaunchedEffect(Unit) { onReserveLiquidity() }
        ReserveScenarioDialog(state, onRefreshLiquidity = onReserveLiquidity) { reserveScenario = false }
    }
    if (creditPlan && canViewSavingsAndCredit) CreditPlanDialog(state) { creditPlan = false }
    if (earningsPlan && state.admin) {
        EarningsPlanDialog(
            state.savingsSupplied, state.market?.optDouble("supplyApy"), state.earningsSharePercent,
            state.earningsShareRevision, state.isLoading, state.message, onRefresh,
            onSaveEarningsShare.takeIf { state.family != null },
        ) { earningsPlan = false }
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
        SettlementDialog(
            state.spending, state.settlementContributions, state.settlementContributionsLoading,
            onRefreshContributions = onLoadSettlementContributions, onClose = { showSettlement = false },
        ) { entries ->
            val payload = JSONArray(entries.map { entry ->
                JSONObject().put("recipient", entry.recipient)
                    .put("amount", entry.amount.toBigDecimal(UsdcDecimals).toPlainString())
            })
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
                onPrepare(
                    FamilyAction.RemoveAdministrator,
                    mapOf("member" to wallet, "currentThreshold" to state.approvalThreshold.toString(), "newThreshold" to after.toString()),
                )
            },
            onChangeThreshold = { after ->
                showAdministrators = false
                onPrepare(
                    FamilyAction.SetApprovalThreshold,
                    mapOf("currentThreshold" to state.approvalThreshold.toString(), "newThreshold" to after.toString()),
                )
            },
        )
    }
    if (showReferenceCurrencies) {
        ReferenceCurrencyDialog(
            selected = state.referenceCurrency,
            available = state.priceSnapshot?.fiatPrices?.keys.orEmpty(),
            onSelect = { codeSelected -> onReferenceCurrency(codeSelected); showReferenceCurrencies = false },
            onClose = { showReferenceCurrencies = false },
        )
    }

    input?.takeUnless { it == Input.Budget && !budgetDraftAvailable }?.let { type ->
        val sheetTitle = when (type) {
            Input.Wallet -> "Wallet"
            Input.Budget -> "Monthly budget"
            Input.Code -> "Open QR code"
            Input.Request -> "Payment request QR"
        }
        KinrillModalSheet(
            title = sheetTitle,
            onDismiss = { input = null },
            headerTrailing = { TextButton(onClick = { input = null }) { Text("Close") } },
        ) {
            if (type == Input.Wallet) {
                WalletDetails(
                    state,
                    onCurrency = { input = null; showReferenceCurrencies = true },
                    onSwitchWallet = { onSwitchWallet(it); input = null },
                    onRefresh = onRefreshWalletFunds,
                )
            } else {
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = field,
                    onValueChange = { field = it },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    label = {
                        Text(when (type) {
                            Input.Budget -> "Budget in USDC"
                            Input.Request -> "Amount in USDC"
                            else -> "Paste QR contents"
                        })
                    },
                    supportingText = if (type == Input.Budget) {
                        {
                            Text(if (state.family == null) "Saved on this device."
                            else "Anyone with the family vault address can read the shared plan. Your wallet signs the update.")
                        }
                    } else null,
                )
            }
            Button(
                modifier = Modifier.fillMaxWidth().height(52.dp),
                enabled = type == Input.Wallet || field.isNotBlank(),
                colors = if (type == Input.Wallet && state.address != null) {
                    ButtonDefaults.buttonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer)
                } else ButtonDefaults.buttonColors(),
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
        }
    }

    qr?.let { codeValue ->
        val link = FamilyLink.decode(codeValue)
        val title = when (link.kind) {
            FamilyLink.Kind.Member -> if (link.targetFamily == null) "My wallet QR" else "Wallet for family invitation"
            FamilyLink.Kind.Family -> "Family invitation QR"
            FamilyLink.Kind.Pay -> "Payment request QR"
        }
        QrCodeDialog(title, codeValue) { qr = null }
    }

    if (action == FamilyAction.Repay) {
        RepaymentDialog(
            state.debt, state.creditUsdc, onRefresh,
            onFund = { openAction(FamilyAction.Fund, "credit") },
            onDismiss = { action = null },
        ) { amount ->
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
    action?.takeUnless {
        it == FamilyAction.Repay || it == FamilyAction.Move ||
            (it == FamilyAction.Pay && state.review?.action == FamilyAction.Pay)
    }?.let { kind ->
        val allowancePayment = kind == FamilyAction.Pay && !state.admin && !approvalOnly
        ActionDialog(
            kind, vault, seedAddress, seedAmount, onDismiss = { action = null }, approvalOnly = approvalOnly, merchantNote = merchantNote,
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
    state.approvalToShare?.let { approvalCode -> QrCodeDialog("Payment approval request", approvalCode, onDismissApprovals) }

    state.review?.let { review ->
        val referencePrice = review.intent.amount?.takeIf {
            state.referenceCurrency != DefaultReferenceCurrency && review.action in setOf(FamilyAction.Pay, FamilyAction.DirectPay)
        }?.let { state.priceSnapshot?.valueOfUsdc(it, state.referenceCurrency) }
        KinrillModalSheet(
            title = "Review transaction",
            dismissable = !state.isLoading,
            onDismiss = { if (!state.isLoading) onCancelReview() },
            headerTrailing = { TextButton(onClick = onCancelReview, enabled = !state.isLoading) { Text("Cancel") } },
        ) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ExpressivePill(
                    text = "Solana Devnet · simulation passed",
                    containerColor = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                    leadingDotColor = colors.secondary,
                )
                ExpressiveCard(cornerRadius = 24.dp) {
                    Text(review.description, style = MaterialTheme.typography.titleMedium)
                    referencePrice?.let {
                        val source = if (state.priceSnapshot?.stale == true) "saved mainnet prices" else "mainnet prices"
                        Text(
                            "≈ ${referenceMoneyFormatter(state.referenceCurrency).format(it)} ${state.referenceCurrency} at $source",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                        CoinGeckoAttribution()
                    }
                }
                ExpressiveCard(cornerRadius = 22.dp, padding = PaddingValues(14.dp)) {
                    Text("Family ${review.family}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    Text("Fee payer ${review.wallet}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                    Text("Network fee ${formatAmount(review.fee, SolDecimals, 0)} SOL", style = MaterialTheme.typography.bodySmall)
                    val payerChange = review.feePayerLamportChange
                    if (payerChange == null) {
                        Text("Account rent and program fees may also apply.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    } else if (payerChange != -review.fee) {
                        val amountText = formatAmount(payerChange.abs(), SolDecimals, 0)
                        val changeLabel = when (payerChange.signum()) {
                            -1 -> "Estimated wallet debit $amountText SOL"
                            1 -> "Estimated wallet credit $amountText SOL"
                            else -> "Estimated wallet SOL change 0 SOL"
                        }
                        Text(changeLabel, style = MaterialTheme.typography.labelLarge, color = colors.tertiary)
                        Text(
                            "Includes the SOL transfers, fees and account rent in this simulation.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    if (review.proposalIndex != null) {
                        Text(
                            "The approved proposal will have a separate execution review.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            Button(
                onClick = onApprove,
                enabled = !state.isLoading,
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                if (state.isLoading) {
                    ExpressiveMorphLoader(size = 24.dp, color = colors.onPrimary)
                } else {
                    Text("Sign with wallet", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

// ---- Ultra-Slim Flush Top Bar + Floating Pill Navigation + Morphing FAB ----

private data class FabMenuAction(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FamilyScaffold(
    pages: List<Page>,
    activeTab: Page,
    snackbar: SnackbarHostState,
    subtitle: String?,
    scrolledBrand: String?,
    scrolledMetric: String?,
    isScrolled: Boolean,
    dockTucked: Boolean,
    walletConnected: Boolean,
    walletLabel: String,
    loading: Boolean,
    canOpenVaults: Boolean,
    isMemberRole: Boolean,
    fabMenuOpen: Boolean,
    fabMenuActions: List<FabMenuAction>,
    onToggleFabMenu: (Boolean) -> Unit,
    onMemberQuickScan: () -> Unit,
    onOpenVaults: () -> Unit,
    onWallet: () -> Unit,
    onNavigate: (Page) -> Unit,
    content: @Composable (PaddingValues, Boolean, androidx.compose.ui.unit.Dp) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val colors = MaterialTheme.colorScheme
        val type = MaterialTheme.typography
        val appName = stringResource(R.string.app_name)
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val headerTextWidth = with(density) {
            (measurer.measure(appName, type.titleSmall, softWrap = false).size.width +
                measurer.measure(walletLabel, type.labelSmall, softWrap = false).size.width).toDp()
        }
        val longestPageLabel = with(density) {
            pages.maxOf { measurer.measure(it.label, type.labelSmall, softWrap = false).size.width }.toDp()
        }
        val useNavigationRail = maxWidth >= 600.dp && maxHeight >= 480.dp
        val railWidth = if (useNavigationRail) maxOf(80.dp, longestPageLabel + 24.dp) else 0.dp
        val compactHeader = headerTextWidth + (28 + 26 + 24 + 40).dp > maxWidth - railWidth
        val floatingBarAvailable = maxWidth - 28.dp - 64.dp
        val navSlotWidth = floatingBarAvailable / pages.size - 6.dp
        val useNavigationSheet = !useNavigationRail && longestPageLabel > navSlotWidth
        var showNavigation by rememberSaveable(useNavigationSheet) { mutableStateOf(false) }

        val topBarBg by animateColorAsState(
            targetValue = if (isScrolled) colors.surfaceContainerLow.copy(alpha = 0.94f) else colors.surface,
            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "topBarBg",
        )
        val topBarBottomPad by animateDpAsState(
            targetValue = if (isScrolled) 4.dp else 6.dp,
            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
            label = "topBarPad",
        )
        val dockOffsetY by animateDpAsState(
            targetValue = if (dockTucked) 14.dp else 0.dp,
            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
            label = "dockY",
        )
        val dockScale by animateFloatAsState(
            targetValue = if (dockTucked) 0.94f else 1f,
            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
            label = "dockScale",
        )

        Row(Modifier.fillMaxSize()) {
            if (useNavigationRail) {
                NavigationRail(
                    modifier = Modifier.widthIn(min = railWidth),
                    containerColor = colors.surfaceContainerLow,
                ) {
                    Spacer(Modifier.height(12.dp))
                    pages.forEach { page ->
                        val selected = activeTab == page
                        NavigationRailItem(
                            selected = selected,
                            onClick = { onNavigate(page) },
                            icon = {
                                Icon(
                                    imageVector = pageIconVector(page, selected),
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp),
                                )
                            },
                            label = { Text(page.label) },
                            colors = NavigationRailItemDefaults.colors(
                                indicatorColor = colors.primaryContainer,
                                selectedIconColor = colors.onPrimaryContainer,
                                selectedTextColor = colors.onSurface,
                                unselectedIconColor = colors.onSurfaceVariant,
                                unselectedTextColor = colors.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }

            Box(Modifier.weight(1f).fillMaxSize()) {
                Scaffold(
                    containerColor = colors.surface,
                    snackbarHost = {
                        SnackbarHost(
                            hostState = snackbar,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    },
                    topBar = {
                        // Ultra-slim flush single-row top bar tucked tight against status bar
                        Surface(color = topBarBg) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .statusBarsPadding()
                                        .padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = topBarBottomPad),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(CircleShape)
                                            .then(if (canOpenVaults) Modifier.clickable(onClick = onOpenVaults) else Modifier)
                                            .padding(vertical = 2.dp, horizontal = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (!compactHeader) {
                                            ExpressiveShapeBadge(
                                                kind = BadgeShapeKind.Clover,
                                                containerColor = colors.primaryContainer,
                                                contentColor = colors.onPrimaryContainer,
                                                size = 24.dp,
                                            ) {
                                                Icon(
                                                    imageVector = KinrillIcons.HomeFilled,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                            }
                                        }
                                        // Always keep Kinrill reachable on screen; show scrolled context beside it
                                        Text(
                                            text = if (scrolledBrand != null && scrolledBrand != appName && !compactHeader) scrolledBrand else appName,
                                            style = type.titleSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val rightMeta = scrolledMetric ?: subtitle
                                        if (!compactHeader && rightMeta != null) {
                                            Text("·", style = type.labelSmall, color = colors.onSurfaceVariant.copy(alpha = 0.5f))
                                            Text(
                                                text = rightMeta,
                                                style = type.labelSmall,
                                                color = if (scrolledMetric != null) colors.primary else colors.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (canOpenVaults && scrolledMetric == null) {
                                                Icon(
                                                    imageVector = KinrillIcons.ExpandMore,
                                                    contentDescription = null,
                                                    tint = colors.onSurfaceVariant,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                            }
                                        }
                                    }

                                    // Slim low-profile tonal wallet chip
                                    Surface(
                                        onClick = onWallet,
                                        enabled = !loading,
                                        shape = CircleShape,
                                        color = colors.surfaceContainer,
                                        contentColor = colors.onSurface,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            if (walletConnected) {
                                                PulsingDot(color = colors.secondary, size = 6.dp)
                                            }
                                            Text(
                                                text = if (compactHeader) "Wallet" else walletLabel,
                                                style = type.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                                if (isScrolled) {
                                    HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant.copy(alpha = 0.7f))
                                }
                            }
                        }
                    },
                    bottomBar = {
                        if (!useNavigationRail && !useNavigationSheet) {
                            // Keep focus, scroll-to and taps above the floating navigation controls.
                            Spacer(Modifier.navigationBarsPadding().height(84.dp))
                        } else if (useNavigationSheet) {
                            Surface(color = colors.surfaceContainerLow, tonalElevation = 2.dp) {
                                FlowRow(
                                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    itemVerticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(activeTab.label, style = type.titleMedium, modifier = Modifier.padding(vertical = 8.dp))
                                    TextButton(onClick = { showNavigation = true }) { Text("Navigate") }
                                }
                            }
                        }
                    },
                ) { padding ->
                    content(padding, useNavigationSheet || compactHeader, 12.dp)
                }

                // FAB Menu Scrim & Staggered Expressive Pills
                androidx.compose.animation.AnimatedVisibility(
                    visible = fabMenuOpen && !useNavigationRail && !useNavigationSheet,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.34f))
                            .clickable { onToggleFabMenu(false) },
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = fabMenuOpen && !useNavigationRail && !useNavigationSheet,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 16.dp, bottom = 84.dp),
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it / 2 } +
                        scaleIn(MaterialTheme.motionScheme.defaultSpatialSpec(), initialScale = 0.85f),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it / 3 } +
                        scaleOut(MaterialTheme.motionScheme.fastSpatialSpec(), targetScale = 0.9f),
                ) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        fabMenuActions.forEach { item ->
                            Surface(
                                onClick = {
                                    onToggleFabMenu(false)
                                    item.onClick()
                                },
                                shape = CircleShape,
                                color = colors.primaryContainer,
                                contentColor = colors.onPrimaryContainer,
                                shadowElevation = 6.dp,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(item.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text(item.label, style = type.labelLarge)
                                }
                            }
                        }
                    }
                }

                // Floating Expressive Pill Navigation + Morphing Context FAB
                if (!useNavigationRail && !useNavigationSheet) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .fillMaxWidth()
                            .widthIn(max = 520.dp)
                            .graphicsLayer {
                                translationY = dockOffsetY.toPx()
                                scaleX = dockScale
                                scaleY = dockScale
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(28.dp),
                            color = colors.surfaceContainerLowest.copy(alpha = 0.96f),
                            shadowElevation = 8.dp,
                            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.SpaceAround,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                pages.forEach { page ->
                                    val selected = activeTab == page
                                    val pillBg by animateColorAsState(
                                        targetValue = if (selected) colors.primaryContainer else Color.Transparent,
                                        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                                        label = "navPillBg",
                                    )
                                    val pillFg by animateColorAsState(
                                        targetValue = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                                        label = "navPillFg",
                                    )
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(22.dp))
                                            .background(pillBg)
                                            .selectable(
                                                selected = selected,
                                                role = Role.Tab,
                                                onClick = { onNavigate(page) },
                                            )
                                            .padding(vertical = 6.dp, horizontal = 2.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Icon(
                                            imageVector = pageIconVector(page, selected),
                                            contentDescription = null,
                                            tint = pillFg,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Text(
                                            text = page.label,
                                            style = type.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                                            color = pillFg,
                                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }

                        // Morphing Context FAB
                        val fabCorner by animateDpAsState(
                            targetValue = if (fabMenuOpen) 28.dp else 18.dp,
                            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                            label = "fabCorner",
                        )
                        val fabRotation by animateFloatAsState(
                            targetValue = if (fabMenuOpen && !isMemberRole) 45f else 0f,
                            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                            label = "fabRot",
                        )
                        val fabBg by animateColorAsState(
                            targetValue = if (fabMenuOpen && !isMemberRole) colors.onSurface else colors.primary,
                            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                            label = "fabBg",
                        )
                        val fabFg by animateColorAsState(
                            targetValue = if (fabMenuOpen && !isMemberRole) colors.surface else colors.onPrimary,
                            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                            label = "fabFg",
                        )
                        Surface(
                            onClick = {
                                if (isMemberRole) onMemberQuickScan()
                                else onToggleFabMenu(!fabMenuOpen)
                            },
                            shape = RoundedCornerShape(fabCorner),
                            color = fabBg,
                            contentColor = fabFg,
                            shadowElevation = 8.dp,
                            modifier = Modifier
                                .size(54.dp)
                                .semantics {
                                    contentDescription = if (isMemberRole) "Quick scan QR" else if (fabMenuOpen) "Close quick actions" else "Quick actions"
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isMemberRole) KinrillIcons.QrCode else KinrillIcons.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp).rotate(fabRotation),
                                )
                            }
                        }
                    }
                }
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
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    pages.forEach { page ->
                        NavigationDrawerItem(
                            label = { Text(page.label) },
                            icon = { Icon(pageIconVector(page, activeTab == page), contentDescription = null) },
                            selected = activeTab == page,
                            onClick = { onNavigate(page); showNavigation = false },
                        )
                    }
                }
            }
        }
    }
}

private fun pageIconVector(page: Page, selected: Boolean): ImageVector = when (page) {
    Page.Home -> if (selected) KinrillIcons.HomeFilled else KinrillIcons.HomeOutlined
    Page.Earn -> if (selected) KinrillIcons.EarnFilled else KinrillIcons.EarnOutlined
    Page.Credit -> if (selected) KinrillIcons.CreditFilled else KinrillIcons.CreditOutlined
    Page.Family -> if (selected) KinrillIcons.FamilyFilled else KinrillIcons.FamilyOutlined
    Page.Activity -> if (selected) KinrillIcons.ActivityFilled else KinrillIcons.ActivityOutlined
}

// ---- Home Page (Admin Dashboard) ----

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Home(
    state: WalletUiState,
    scrollState: ScrollState,
    budgetSectionModifier: Modifier,
    onConnect: () -> Unit,
    onOpenCode: () -> Unit,
    onCreate: () -> Unit,
    onBudget: () -> Unit,
    onReserveScenario: () -> Unit,
    onCurrency: () -> Unit,
    onManageVaults: () -> Unit,
    stackAccountValues: Boolean,
    navigate: (Page) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val ext = LocalKinrillColors.current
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

    // Parallax Bento Hero Card
    val heroParallaxModifier = Modifier.graphicsLayer {
        val y = scrollState.value.toFloat().coerceIn(0f, 360f)
        translationY = y * 0.14f
        val s = 1f - (y / 360f) * 0.04f
        scaleX = s
        scaleY = s
        alpha = 1f - (y / 360f) * 0.18f
    }

    Surface(
        modifier = Modifier.fillMaxWidth().then(heroParallaxModifier),
        shape = RoundedCornerShape(32.dp),
        color = ext.heroMid,
        contentColor = ext.heroText,
    ) {
        Box(
            Modifier.background(
                Brush.linearGradient(listOf(ext.heroStart, ext.heroMid, ext.heroEnd)),
            ),
        ) {
            // Rotating Clover organic background ornament
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(164.dp)
                    .graphicsLayer {
                        translationX = 40.dp.toPx()
                        translationY = 44.dp.toPx()
                        rotationZ = scrollState.value * 0.12f
                    }
                    .clip(badgePolygonShape(BadgeShapeKind.Clover))
                    .background(Color.White.copy(alpha = 0.12f)),
            )

            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Estimated net assets",
                        style = MaterialTheme.typography.labelLarge,
                        color = ext.heroText.copy(alpha = 0.88f),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            onClick = onCurrency,
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.16f),
                            contentColor = ext.heroText,
                        ) {
                            Text(
                                "Currency · $code",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        ExpressivePill(
                            text = "Devnet",
                            containerColor = Color.White.copy(alpha = 0.14f),
                            contentColor = ext.heroAccent,
                            leadingDotColor = ext.heroAccent,
                        )
                    }
                }

                val value = coverage?.netValue?.takeIf { marketPrices.isNotEmpty() }
                val valueFadeSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                AnimatedContent(
                    targetState = value?.let(money::format) ?: "—",
                    transitionSpec = { fadeIn(valueFadeSpec) togetherWith fadeOut(valueFadeSpec) },
                    label = "netAssetsValue",
                ) { displayed ->
                    Text(displayed, style = MaterialTheme.typography.displayMedium)
                }

                Text(
                    if (showAmounts) "Test assets · $code mainnet reference prices"
                    else "Your household’s shared financial account",
                    color = ext.heroMuted,
                    style = MaterialTheme.typography.bodySmall,
                )

                // 3-Vault Portfolio Allocation Bar when family balances exist
                if (showAmounts) {
                    val spendVal = spending.toBigDecimal(UsdcDecimals).toFloat()
                    val saveVal = ((state.savings ?: BigInteger.ZERO) + (state.savingsSupplied ?: BigInteger.ZERO))
                        .toBigDecimal(UsdcDecimals).toFloat()
                    val solPrice = marketPrices["SOL"]?.toFloat() ?: 0f
                    val creditVal = ((state.collateral ?: BigInteger.ZERO).toBigDecimal(SolDecimals).toFloat() * solPrice) +
                        (state.creditUsdc ?: BigInteger.ZERO).toBigDecimal(UsdcDecimals).toFloat()
                    if (spendVal + saveVal + creditVal > 0f) {
                        PortfolioAllocationBar(spendVal, saveVal, creditVal)
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = if (state.address == null) onConnect else if (state.family == null) onCreate else onOpenCode,
                        colors = ButtonDefaults.buttonColors(containerColor = ext.heroAccent, contentColor = ext.heroOnAccent),
                    ) {
                        Text(
                            if (state.address == null) "Connect wallet"
                            else if (state.family == null) "Create family"
                            else "Open family code",
                        )
                    }
                    if (state.address != null && state.family == null) {
                        FilledTonalButton(
                            onClick = onOpenCode,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color.White.copy(alpha = 0.16f),
                                contentColor = ext.heroText,
                            ),
                        ) { Text("Join family") }
                    }
                }
            }
        }
    }

    if (marketPrices.isNotEmpty()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            CoinGeckoAttribution()
        }
    }

    // Priority Attention Banner for Proposals & Payment Requests
    val requestCount = state.paymentRequests.count { it.approval.expires > System.currentTimeMillis() / 1000 }
    if (state.admin && (state.proposals.isNotEmpty() || requestCount > 0)) {
        ExpressiveCard(
            containerColor = colors.tertiaryContainer,
            contentColor = colors.onTertiaryContainer,
            cornerRadius = 24.dp,
            padding = PaddingValues(14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(colors.tertiary),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${state.proposals.size + requestCount}",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onTertiary,
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.proposals.isNotEmpty()) {
                            FilledTonalButton(onClick = { navigate(Page.Family) }) {
                                Text("Review pending proposals")
                            }
                        }
                        if (requestCount > 0) {
                            OutlinedButton(onClick = { navigate(Page.Family) }) {
                                Text("Payment requests · $requestCount")
                            }
                        }
                    }
                }
            }
        }
    }

    // Grouped Expressive Family Accounts
    ExpressiveStaggeredItem(index = 1) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Section("Family accounts")
                if (state.address != null && (state.family != null || state.savedFamilies.isNotEmpty())) {
                    TextButton(onClick = onManageVaults) { Text("Manage") }
                }
            }
            val shortfall = if (state.admin && state.limits.isNotEmpty()) {
                allowanceFunding(state.limits, state.spending, state.chainTime)?.shortfall?.takeIf { it.signum() > 0 }
            } else null
            FamilyAccountRow(
                page = Page.Family,
                badgeKind = BadgeShapeKind.Clover,
                badgeBg = colors.primaryContainer,
                badgeFg = colors.onPrimaryContainer,
                title = "Spending",
                detail = shortfall?.let { "${usdc(it)} shortfall" } ?: "Family allowances",
                detailColor = if (shortfall != null) colors.error else colors.onSurfaceVariant,
                badgePill = null,
                value = state.spending?.let(::usdc),
                position = GroupedPosition.First,
                stackValue = stackAccountValues,
                onClick = navigate,
            )
            val realized = state.earnings?.realized?.takeIf { state.admin && state.earnings.complete }
            val supplyApy = state.market?.optDouble("supplyApy")?.takeIf(Double::isFinite)
            FamilyAccountRow(
                page = Page.Earn,
                badgeKind = BadgeShapeKind.Cookie,
                badgeBg = colors.secondaryContainer,
                badgeFg = colors.onSecondaryContainer,
                title = "Savings",
                detail = realized?.let { "${usdc(it)} realized" } ?: "Kamino Lend",
                detailColor = colors.onSurfaceVariant,
                badgePill = supplyApy?.let { "${percent(it)} APY" },
                value = state.savings?.let { usdc(it + (state.savingsSupplied ?: BigInteger.ZERO)) },
                position = GroupedPosition.Middle,
                stackValue = stackAccountValues,
                onClick = navigate,
            )
            val ltv = state.market?.optString("protocolLtv")?.toBigDecimalOrNull()?.takeIf { state.debt?.signum() == 1 }
            FamilyAccountRow(
                page = Page.Credit,
                badgeKind = BadgeShapeKind.Arch,
                badgeBg = colors.tertiaryContainer,
                badgeFg = colors.onTertiaryContainer,
                title = "Credit",
                detail = "SOL-backed USDC",
                detailColor = colors.onSurfaceVariant,
                badgePill = ltv?.let { "${percent(it.toDouble())} LTV" },
                value = state.debt?.let(::usdc),
                position = GroupedPosition.Last,
                stackValue = stackAccountValues,
                onClick = navigate,
            )
        }
    }

    // Household Budget Dashboard with Wavy Progress
    ExpressiveStaggeredItem(index = 2) {
        Column(budgetSectionModifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Section("Household budget")
                TextButton(onClick = onBudget) { Text("Edit budget") }
            }
            ExpressiveCard {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Monthly overview", style = MaterialTheme.typography.titleMedium)
                    coverage?.months?.let {
                        ExpressivePill(text = "≈ $it mo. cover")
                    }
                }
                val spent = state.monthlySpending?.spend
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    maxItemsInEachRow = if (stackAccountValues) 1 else 2,
                ) {
                    ExpressiveMetricTile("Spent this month", spent?.let(::usdc) ?: "—", Modifier.weight(1f))
                    ExpressiveMetricTile(
                        if (state.budgetRevision > 0) "Shared monthly plan" else "Monthly plan",
                        usdc(state.budget, minDecimals = 0),
                        Modifier.weight(1f),
                    )
                }
                if (spent != null) {
                    val progress = (spent.toDouble() / state.budget.toDouble()).toFloat().coerceIn(0f, 1f)
                    val remaining = state.budget - spent
                    val planColor = if (remaining.signum() < 0) colors.error else colors.primary
                    ExpressiveWavyProgress(progress = progress, color = planColor)
                    Text(
                        if (remaining.signum() < 0) "${usdc(-remaining)} over the plan"
                        else "${usdc(remaining)} left in the plan",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (remaining.signum() < 0) colors.error else colors.onSurface,
                    )
                    val fundingGap = spending?.let { remaining - it }?.takeIf { it.signum() > 0 }
                    if (fundingGap != null) {
                        Text(
                            "${usdc(fundingGap)} still needed in Spending",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        if (liveCoverage?.canCover(remaining) == true) {
                            Text(
                                "Estimated reserves cover the rest of this month’s plan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    Text("Confirmed payments · Calendar month in UTC", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                } else if (state.family != null) {
                    Text(
                        if (state.monthlySpendingLoading) "Checking confirmed payments…" else "Monthly spending is unavailable",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                Text(
                    coverage?.months?.let { "Reserve coverage · ≈ $it mo." } ?: "Reserve coverage · —",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                if (liveCoverage?.canCover(state.budget) == false) {
                    Text("Net reserves cover less than a full month.", style = MaterialTheme.typography.bodySmall, color = colors.error)
                }
                if (state.admin) {
                    FilledTonalButton(onClick = onReserveScenario, modifier = Modifier.fillMaxWidth()) {
                        Text("Test reserve coverage")
                    }
                }
                val time = quotes?.asOf?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) }
                val freshness = if (marketPrices.isEmpty()) "$code reference prices unavailable"
                else if (quotes?.stale == true) "$code saved quotes" else "$code reference prices"
                Text(
                    listOfNotNull(freshness, time?.takeIf { marketPrices.isNotEmpty() }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

// ---- Member Home ----

@Composable
private fun MemberHome(
    limits: List<SpendingLimit>,
    chainTime: Long,
    loading: Boolean,
    payments: List<FamilyReceipt>,
    sentRequestCount: Int,
    prices: MarketPrices?,
    currencyCode: String,
    scrollState: ScrollState,
    onCurrency: () -> Unit,
    onScan: () -> Unit,
    onRequest: () -> Unit,
    onOpenFamily: () -> Unit,
    onActivity: () -> Unit,
    onRefresh: () -> Unit,
    onReceipt: (String) -> Unit,
) {
    val ext = LocalKinrillColors.current
    val heroParallax = Modifier.graphicsLayer {
        val y = scrollState.value.toFloat().coerceIn(0f, 340f)
        translationY = y * 0.14f
        val s = 1f - (y / 340f) * 0.04f
        scaleX = s
        scaleY = s
    }

    Surface(
        modifier = Modifier.fillMaxWidth().then(heroParallax),
        shape = RoundedCornerShape(32.dp),
        color = ext.heroMid,
        contentColor = ext.heroText,
    ) {
        Box(Modifier.background(Brush.linearGradient(listOf(ext.heroStart, ext.heroMid, ext.heroEnd)))) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(148.dp)
                    .graphicsLayer {
                        translationX = 36.dp.toPx()
                        translationY = (-34).dp.toPx()
                        rotationZ = scrollState.value * 0.12f
                    }
                    .clip(badgePolygonShape(BadgeShapeKind.Clover))
                    .background(Color.White.copy(alpha = 0.12f)),
            )
            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Your spending allowance", style = MaterialTheme.typography.labelLarge, color = ext.heroText.copy(alpha = 0.88f))
                    Surface(
                        onClick = onCurrency,
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.16f),
                        contentColor = ext.heroText,
                    ) {
                        Text(
                            "Currency · $currencyCode",
                            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                if (limits.isEmpty()) {
                    Text(
                        if (loading) "Checking family access…" else "No allowance is available for this wallet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.heroMuted,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onOpenFamily,
                            colors = ButtonDefaults.buttonColors(containerColor = ext.heroAccent, contentColor = ext.heroOnAccent),
                        ) { Text("Family options") }
                        OutlinedButton(
                            onClick = onRefresh,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.heroText),
                        ) { Text("Refresh") }
                    }
                } else {
                    limits.forEach { limit ->
                        val available = limit.available(chainTime)
                        Text(usdc(available), style = MaterialTheme.typography.displaySmall)
                        if (currencyCode != DefaultReferenceCurrency) {
                            val local = prices?.valueOfUsdc(available, currencyCode)
                            val freshness = if (prices?.stale == true) " · saved quote" else ""
                            Text(
                                local?.let { "≈ ${referenceMoneyFormatter(currencyCode).format(it)} $currencyCode$freshness" }
                                    ?: "$currencyCode reference price unavailable",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ext.heroMuted,
                            )
                        }
                        AllowanceUsage(
                            limit = limit,
                            chainTime = chainTime,
                            color = ext.heroAccent,
                            trackColor = Color.White.copy(alpha = 0.22f),
                            textColor = ext.heroMuted,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(
                            onClick = onScan,
                            colors = ButtonDefaults.buttonColors(containerColor = ext.heroAccent, contentColor = ext.heroOnAccent),
                        ) { Text("Scan to pay") }
                        FilledTonalButton(
                            onClick = onRequest,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color.White.copy(alpha = 0.18f),
                                contentColor = ext.heroText,
                            ),
                        ) { Text("Request payment") }
                        OutlinedButton(
                            onClick = onOpenFamily,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.heroText),
                        ) { Text("Allowance details") }
                    }
                }
            }
        }
    }

    if (currencyCode != DefaultReferenceCurrency && limits.isNotEmpty() && prices?.forCurrency(currencyCode)?.containsKey("USDC") == true) {
        CoinGeckoAttribution()
    }
    if (sentRequestCount > 0) {
        OutlinedButton(onClick = onActivity, modifier = Modifier.fillMaxWidth()) {
            Text("Sent requests · $sentRequestCount")
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Section("Recent payments")
            TextButton(onClick = onActivity) { Text("View activity") }
        }
        if (payments.isEmpty()) {
            ExpressiveCard { Text("No confirmed family payments yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            payments.forEachIndexed { idx, receipt ->
                val pos = when {
                    payments.size == 1 -> GroupedPosition.Single
                    idx == 0 -> GroupedPosition.First
                    idx == payments.lastIndex -> GroupedPosition.Last
                    else -> GroupedPosition.Middle
                }
                ReceiptRow(receipt, receipt.member, position = pos) { onReceipt(receipt.id) }
            }
        }
    }
}

// ---- Earn Page ----

@Composable
private fun EarnPageContent(
    state: WalletUiState,
    scrollState: ScrollState,
    onConnect: () -> Unit,
    onCreate: () -> Unit,
    onOpenAction: (FamilyAction, String) -> Unit,
    onRefresh: () -> Unit,
    onShareEarnings: () -> Unit,
    onPlanEarnings: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Title("Earn", "USDC savings for the household")
    if (state.family == null) {
        ExpressiveCard {
            Text("Create a family to supply USDC to Kamino Lend.", color = colors.onSurfaceVariant)
            if (state.address == null) Button(onClick = onConnect) { Text("Connect wallet") }
            else Button(onClick = onCreate, enabled = !state.isLoading) { Text("Create family") }
        }
    } else {
        val apy = state.market?.optDouble("supplyApy")?.takeIf(Double::isFinite)
        ExpressiveCard(cornerRadius = 30.dp) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Supplied to Kamino Lend", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Text(
                        state.savingsSupplied?.let(::usdc) ?: "—",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                if (apy != null) {
                    ExpressiveShapeBadge(
                        kind = BadgeShapeKind.Cookie,
                        containerColor = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                        size = 66.dp,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.graphicsLayer { rotationZ = scrollState.value * 0.1f },
                        ) {
                            Text(percent(apy), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold)
                            Text("APY", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            if (apy != null) {
                Text("Variable supply APY: ${percent(apy)}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ExpressiveMetricTile("Ready to supply", state.savings?.let(::usdc) ?: "—", Modifier.weight(1f))
                ExpressiveMetricTile(
                    "SOL for account setup",
                    state.savingsSol?.let { "${formatAmount(it, 9)} SOL" } ?: "—",
                    Modifier.weight(1f),
                )
            }
            if (state.admin) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onOpenAction(FamilyAction.Supply, "savings") },
                        enabled = !state.isLoading,
                        modifier = Modifier.weight(1f),
                    ) { Text("Supply") }
                    FilledTonalButton(
                        onClick = { onOpenAction(FamilyAction.Redeem, "savings") },
                        enabled = !state.isLoading,
                        modifier = Modifier.weight(1f),
                    ) { Text("Redeem") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ConnectedActionItem("Add USDC", 0, 3, { onOpenAction(FamilyAction.Fund, "savings") }, Modifier.weight(1f))
                    ConnectedActionItem("Add SOL for rent", 1, 3, { onOpenAction(FamilyAction.FundSol, "savings") }, Modifier.weight(1f))
                    ConnectedActionItem("Move USDC", 2, 3, { onOpenAction(FamilyAction.Move, "savings") }, Modifier.weight(1f))
                }
            } else {
                OutlinedButton(onClick = onRefresh) { Text("Refresh position") }
            }
        }
    }
    if (state.admin && (state.family != null || state.earnings != null)) {
        SavingsHistory(state.earnings, state.earningsSharePercent, state.isLoading, onRefresh, onShareEarnings)
    }
    if (state.admin) {
        OutlinedButton(onClick = onPlanEarnings, modifier = Modifier.fillMaxWidth()) {
            Text("Plan earnings sharing")
        }
    }
}

@Composable
private fun SavingsHistory(
    earnings: SavingsEarnings?,
    sharePercent: Int?,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onShare: () -> Unit,
) {
    val openUri = LocalUriHandler.current
    val colors = MaterialTheme.colorScheme
    val muted = colors.onSurfaceVariant
    ExpressiveCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Earnings", style = MaterialTheme.typography.titleLarge)
            if (sharePercent != null) {
                ExpressivePill("Saved split · $sharePercent%", colors.secondaryContainer, colors.onSecondaryContainer)
            }
        }
        when {
            earnings == null -> Text("Checking savings history…", color = muted)
            !earnings.complete -> Text("Savings history could not be verified. Refresh before sharing earnings.", color = muted)
            else -> {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExpressiveMetricTile("Net realized earnings", earnings.realized?.let(::usdc) ?: "—", Modifier.weight(1f), valueColor = colors.secondary)
                    ExpressiveMetricTile("Redeemed earnings available to share", earnings.available?.let(::usdc) ?: "—", Modifier.weight(1f))
                }
                // Dual-tone visual split bar when sharePercent is configured
                if (sharePercent != null && sharePercent in 1..99) {
                    Row(
                        Modifier.fillMaxWidth().height(10.dp).clip(CircleShape),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box(Modifier.weight(sharePercent.toFloat()).fillMaxSize().clip(CircleShape).background(colors.primary))
                        Box(Modifier.weight((100 - sharePercent).toFloat()).fillMaxSize().clip(CircleShape).background(colors.secondaryContainer))
                    }
                }
                earnings.shared?.let { Metric("Earnings moved to Spending", usdc(it)) }
                Metric("Principal still supplied", earnings.principal?.let(::usdc) ?: "—")
                if (earnings.receipts.isEmpty()) Text("Supply or redeem USDC to start your savings history.", color = muted)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val available = earnings?.available?.takeIf { earnings.complete }
            FilledTonalButton(onClick = onShare, enabled = !isLoading && available != null && available.signum() > 0) {
                Text("Share earnings")
            }
            OutlinedButton(onClick = onRefresh, enabled = !isLoading) { Text("Refresh history") }
        }
        if (earnings != null && earnings.receipts.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                earnings.receipts.forEachIndexed { idx, receipt ->
                    val pos = when {
                        earnings.receipts.size == 1 -> GroupedPosition.Single
                        idx == 0 -> GroupedPosition.First
                        idx == earnings.receipts.lastIndex -> GroupedPosition.Last
                        else -> GroupedPosition.Middle
                    }
                    GroupedSurfaceCard(
                        position = pos,
                        containerColor = colors.surfaceContainerLow,
                        onClick = { openUri.openUri("https://explorer.solana.com/tx/${receipt.signature}?cluster=devnet") },
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val actionLabel = when (receipt.kind) {
                                "supply" -> "Supplied"
                                "redeem" -> "Redeemed"
                                else -> "Shared"
                            }
                            Column(Modifier.weight(1f)) {
                                Text("$actionLabel ${usdc(receipt.amount)}", style = MaterialTheme.typography.titleSmall)
                                val details = listOfNotNull(
                                    receipt.earnings?.let { "Realized ${usdc(it)}" },
                                    receipt.timestampSeconds?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it * 1_000)) },
                                )
                                if (details.isNotEmpty()) {
                                    Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = muted)
                                }
                            }
                            Icon(KinrillIcons.ChevronRight, contentDescription = null, tint = muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

// ---- Credit Page ----

@Composable
private fun CreditPageContent(
    state: WalletUiState,
    stackAccountValues: Boolean,
    onOpenAction: (FamilyAction, String) -> Unit,
    onRefreshAll: () -> Unit,
    onMarketHistory: () -> Unit,
    onPlanCredit: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Title("Credit", "SOL-backed USDC borrowing")
    if (state.family != null) {
        ExpressiveCard(cornerRadius = 30.dp) {
            val ltv = state.market?.optString("protocolLtv")?.toBigDecimalOrNull()
            val threshold = state.market?.optString("liquidationLtv")?.toBigDecimalOrNull()
            val borrowApy = state.market?.optDouble("borrowApy")?.takeIf(Double::isFinite)

            if (ltv != null && threshold != null && state.debt?.signum() == 1) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                    Column {
                        Text("Position health · Kamino LTV", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Text(percent(ltv.toDouble()), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
                    }
                    borrowApy?.let {
                        ExpressivePill("${percent(it)} APY", colors.tertiaryContainer, colors.onTertiaryContainer)
                    }
                }
                CreditHealthGauge(ltv = ltv.toFloat(), liquidationThreshold = threshold.toFloat())
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                maxItemsInEachRow = if (stackAccountValues) 1 else 2,
            ) {
                ExpressiveMetricTile("SOL collateral", state.collateral?.let { "${formatAmount(it, 9)} SOL" } ?: "—", Modifier.weight(1f))
                ExpressiveMetricTile("Unpledged SOL", state.creditSol?.let { "${formatAmount(it, 9)} SOL" } ?: "—", Modifier.weight(1f))
                ExpressiveMetricTile("USDC debt", state.debt?.let(::usdc) ?: "—", Modifier.weight(1f))
                ExpressiveMetricTile("Ready to move or repay", state.creditUsdc?.let(::usdc) ?: "—", Modifier.weight(1f))
            }

            val oracles = state.market?.optJSONObject("oraclePrices")
            val maxBorrow = state.market?.optString("maxBorrow")?.toBigIntegerOrNull()
            if (oracles != null) Metric("Estimated available to borrow", usdc(maxBorrow ?: BigInteger.ZERO))
            borrowApy?.let {
                Text("Variable borrow APY: ${percent(it)}", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                val interest = state.debt?.takeIf { d -> d.signum() > 0 }?.let { d -> estimateBorrowInterest(d, it, 30) }
                if (interest != null) {
                    Metric("Estimated interest over 30 days", usdc(interest))
                    Text("Assumes today’s APY and an unchanged loan balance.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            if (state.debt?.signum() == 1) CreditPositionRisk(state.market)
            else if (oracles == null) Text("Kamino oracle prices are unavailable. Refresh before borrowing.", color = colors.onSurfaceVariant)

            if (state.admin) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onOpenAction(FamilyAction.Borrow, "credit") },
                        enabled = !state.isLoading && oracles != null && maxBorrow != null && maxBorrow.signum() > 0,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.tertiary, contentColor = colors.onTertiary),
                    ) { Text("Borrow") }
                    FilledTonalButton(
                        onClick = { onOpenAction(FamilyAction.Repay, "credit") },
                        enabled = !state.isLoading,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.tertiaryContainer,
                            contentColor = colors.onTertiaryContainer,
                        ),
                    ) { Text("Repay") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ConnectedActionItem("Add SOL", 0, 3, { onOpenAction(FamilyAction.FundSol, "credit") }, Modifier.weight(1f))
                    ConnectedActionItem("Post collateral", 1, 3, { onOpenAction(FamilyAction.Collateralize, "credit") }, Modifier.weight(1f))
                    ConnectedActionItem("Release", 2, 3, { onOpenAction(FamilyAction.Release, "credit") }, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ConnectedActionItem("Add USDC", 0, 3, { onOpenAction(FamilyAction.Fund, "credit") }, Modifier.weight(1f))
                    ConnectedActionItem("Move USDC", 1, 3, { onOpenAction(FamilyAction.Move, "credit") }, Modifier.weight(1f))
                    ConnectedActionItem("Refresh market", 2, 3, onRefreshAll, Modifier.weight(1f))
                }
            } else {
                OutlinedButton(onClick = onRefreshAll) { Text("Refresh market") }
            }
        }
    }
    FilledTonalButton(onClick = onPlanCredit, modifier = Modifier.fillMaxWidth()) { Text("Test planned borrowing") }
    StressTest(state, onMarketHistory)
}

// ---- Family Page ----

@Composable
private fun FamilyPageContent(
    state: WalletUiState,
    selectedPayment: com.uncharted.kinrill.domain.ReceivedPaymentRequest?,
    planningPaymentFunding: Boolean,
    pendingProposals: List<com.uncharted.kinrill.domain.FamilyProposal>,
    ownAllowances: List<SpendingLimit>,
    visibleAllowances: List<SpendingLimit>,
    allowancesByMember: Map<String, List<SpendingLimit>>,
    onConnect: () -> Unit,
    onCreate: () -> Unit,
    onShowVaults: () -> Unit,
    onScanCode: () -> Unit,
    onOpenCode: () -> Unit,
    onOpenAction: (FamilyAction, String, String, SpendingLimit?) -> Unit,
    onShowSettlement: () -> Unit,
    onShowAdministrators: () -> Unit,
    onShowQr: (String) -> Unit,
    onOpenPaymentRequest: (String) -> Unit,
    onBackPaymentRequest: () -> Unit,
    onDeclinePaymentRequest: (String) -> Unit,
    onRemovePaymentRequest: (String) -> Unit,
    onPlanPaymentFunding: () -> Unit,
    onPrepare: (FamilyAction, Map<String, String>) -> Unit,
    onTransferForRequest: (String, BigInteger) -> Unit,
    onRedeemForRequest: (BigInteger) -> Unit,
    onBorrowForRequest: (BigInteger) -> Unit,
    onOpenPaymentInbox: () -> Unit,
    onPaymentRequestAlerts: (Boolean) -> Unit,
    onAlerts: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onRecipientList: (String) -> Unit,
    onAllowanceActivity: (String) -> Unit,
    onRevokeMemberAll: (String) -> Unit,
    onRequestQr: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Title("Family", "Shared spending with independent wallets")

    if (selectedPayment != null) {
        PaymentRequestPanel(
            entry = selectedPayment,
            state = state,
            planning = planningPaymentFunding,
            onBack = onBackPaymentRequest,
            onDecline = { onDeclinePaymentRequest(selectedPayment.id) },
            onRemove = { onRemovePaymentRequest(selectedPayment.id) },
            onPlan = onPlanPaymentFunding,
            onPayment = { onPrepare(FamilyAction.DirectPay, mapOf("approvalId" to selectedPayment.id)) },
            onTransfer = onTransferForRequest,
            onRedeem = onRedeemForRequest,
            onBorrow = onBorrowForRequest,
            onRefresh = onRefresh,
        )
    }

    if (pendingProposals.isNotEmpty()) {
        Text("Pending proposals", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        pendingProposals.forEach { proposal ->
            val openUri = LocalUriHandler.current
            ExpressiveCard(
                containerColor = colors.tertiaryContainer,
                contentColor = colors.onTertiaryContainer,
                cornerRadius = 26.dp,
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Proposal #${proposal.index}", style = MaterialTheme.typography.titleMedium)
                    // Visual vote progress dots
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        repeat(state.approvalThreshold.coerceAtLeast(1).coerceAtMost(5)) { idx ->
                            Box(
                                Modifier.size(9.dp).clip(CircleShape).background(
                                    if (idx < proposal.approved.size) colors.secondary else colors.onTertiaryContainer.copy(alpha = 0.25f),
                                ),
                            )
                        }
                    }
                }
                Text(proposal.description, color = colors.onTertiaryContainer.copy(alpha = 0.85f))
                if (proposal.reviewHash == null) {
                    Text(
                        "Full review is unavailable in Kinrill. Inspect the proposal in Explorer.",
                        color = colors.onTertiaryContainer.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    if (proposal.status == "Approved") "Approved by ${proposal.approved.size}"
                    else "${proposal.approved.size} of ${state.approvalThreshold} approvals",
                    style = MaterialTheme.typography.labelLarge,
                )
                if (proposal.cancelled.isNotEmpty()) {
                    Text("${proposal.cancelled.size} of ${state.approvalThreshold} cancellation votes")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val fields = mapOf("index" to proposal.index)
                    val reviewed = proposal.reviewHash?.let { fields + ("reviewHash" to it) }
                    if (proposal.status == "Approved") {
                        if (reviewed != null) {
                            Button(onClick = { onPrepare(FamilyAction.Execute, reviewed) }, enabled = !state.isLoading) {
                                Text("Review execution")
                            }
                        }
                        if (state.address !in proposal.cancelled) {
                            OutlinedButton(onClick = { onPrepare(FamilyAction.Cancel, fields) }, enabled = !state.isLoading) {
                                Text("Review cancellation")
                            }
                        }
                    } else {
                        if (reviewed != null && state.address !in proposal.approved) {
                            Button(onClick = { onPrepare(FamilyAction.Approve, reviewed) }, enabled = !state.isLoading) {
                                Text("Review approval")
                            }
                        }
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
    }

    if (state.admin && selectedPayment == null && state.family != null &&
        (state.address != null || state.paymentRequests.isNotEmpty())) {
        PaymentRequestList(
            state = state,
            onOpen = onOpenPaymentRequest,
            onSwipeDecline = onDeclinePaymentRequest,
            onSync = onOpenPaymentInbox,
            onAlerts = { onPaymentRequestAlerts(!state.paymentRequestAlertsEnabled) },
        )
    }

    // Spending Vault & Core Actions Card
    ExpressiveCard {
        if (state.admin) Metric("Spending vault", state.spending?.let(::usdc) ?: "—")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (state.address == null) {
                Button(onClick = onConnect) { Text("Connect wallet") }
            } else {
                if (state.family == null) {
                    Button(onClick = onCreate, enabled = !state.isLoading) { Text("Create family") }
                }
                if (state.family != null || state.savedFamilies.isNotEmpty()) {
                    OutlinedButton(onClick = onShowVaults, enabled = !state.isLoading) { Text("Manage vaults") }
                }
                FilledTonalButton(onClick = onScanCode) { Text("Scan QR") }
                TextButton(onClick = onOpenCode) { Text("Open QR code") }
                if (state.family != null && (state.admin || ownAllowances.isNotEmpty())) {
                    OutlinedButton(onClick = { onOpenAction(FamilyAction.Fund, "spending", "", null) }) { Text("Add funds") }
                    OutlinedButton(onClick = { onOpenAction(if (state.admin) FamilyAction.DirectPay else FamilyAction.Pay, "spending", "", null) }) { Text("Pay") }
                    if (state.admin) {
                        OutlinedButton(onClick = { onOpenAction(FamilyAction.Move, "spending", "", null) }) { Text("Move USDC") }
                    }
                    if (state.admin && state.spending?.signum() == 1) {
                        OutlinedButton(onClick = onShowSettlement, enabled = !state.isLoading) { Text("Settle balance") }
                    }
                    if (state.admin && state.liquidSol?.signum() == 1) {
                        OutlinedButton(onClick = { onOpenAction(FamilyAction.WithdrawSol, "spending", "", null) }, enabled = !state.isLoading) {
                            Text("Withdraw SOL")
                        }
                    }
                    if (!state.admin) {
                        OutlinedButton(onClick = { onOpenAction(FamilyAction.Fund, "credit", "", null) }) {
                            Text("Contribute to repayment")
                        }
                    }
                }
            }
        }
    }

    if (state.admin) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onOpenAction(FamilyAction.Limit, "spending", "", null) },
                enabled = !state.isLoading,
                modifier = Modifier.weight(1f),
            ) { Text("Set allowance") }
            OutlinedButton(
                onClick = onShowAdministrators,
                enabled = !state.isLoading && state.administrators.isNotEmpty(),
                modifier = Modifier.weight(1f),
            ) { Text("Manage administrators") }
        }
    }

    if (state.admin && state.limits.isNotEmpty()) {
        AllowanceFundingPanel(
            funding = allowanceFunding(state.limits, state.spending, state.chainTime),
            refreshing = state.familyAccessLoading,
            canFund = state.address != null && !state.isLoading && !state.familyAccessLoading,
            onFund = { amount ->
                onOpenAction(FamilyAction.Fund, "spending", amount.toBigDecimal(UsdcDecimals).stripTrailingZeros().toPlainString(), null)
            },
        )
    }

    visibleAllowances.forEach { limit ->
        ExpressiveCard {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ExpressiveShapeBadge(
                        kind = BadgeShapeKind.Clover,
                        containerColor = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                        size = 42.dp,
                    ) {
                        Text(
                            limit.member.take(2),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    Column {
                        Text(
                            if (state.admin) shorten(limit.member) else "Available allowance",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurfaceVariant,
                        )
                        Text(usdc(limit.available(state.chainTime)), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
            AllowanceUsage(limit, state.chainTime)
            if (limit.recipients.isEmpty()) {
                Text("No approved recipients in Kinrill", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            } else {
                TextButton(onClick = { onRecipientList(limit.address) }) {
                    val count = limit.recipients.size
                    Text(if (count == 1) "1 approved recipient" else "$count approved recipients")
                }
            }
            if (state.admin) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ConnectedActionItem(
                        label = "View allowance activity",
                        index = 0,
                        count = 3,
                        onClick = { onAllowanceActivity(limit.address) },
                    )
                    ConnectedActionItem(
                        label = "Edit allowance",
                        index = 1,
                        count = 3,
                        onClick = { onOpenAction(FamilyAction.Limit, "spending", "", limit) },
                    )
                    ConnectedActionItem(
                        label = "Revoke",
                        index = 2,
                        count = 3,
                        destructive = true,
                        enabled = !state.isLoading && !state.familyAccessLoading,
                        onClick = { onPrepare(FamilyAction.Revoke, mapOf("limit" to limit.address)) },
                    )
                    val memberAllowances = allowancesByMember.getValue(limit.member)
                    if (memberAllowances.first() == limit && memberAllowances.size > 1) {
                        TextButton(
                            onClick = { onRevokeMemberAll(limit.member) },
                            enabled = !state.isLoading && !state.familyAccessLoading,
                        ) { Text("Revoke all for this wallet") }
                    }
                }
            }
        }
    }

    // 3-Card Expressive QR Quick Strip
    val wallet = state.address
    if (wallet != null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            QrShortcutCard("My wallet QR", "Share address", Modifier.weight(1f)) {
                onShowQr(FamilyLink(FamilyLink.Kind.Member, wallet).encode())
            }
            QrShortcutCard("Payment QR", "Request USDC", Modifier.weight(1f), onClick = onRequestQr)
            state.family?.takeIf { state.admin }?.let { family ->
                QrShortcutCard("Family QR", "Invite vault", Modifier.weight(1f)) {
                    onShowQr(FamilyLink(FamilyLink.Kind.Family, family).encode())
                }
            }
        }
    }

    // Native M3 Expressive Switch Card for Family Vault Alerts
    if (state.admin) {
        ExpressiveSwitchCard(
            title = "Family vault alerts",
            subtitle = "Get reminders for proposals that need your vote, spending, USDC funding, reserve coverage and collateral risk.",
            checked = state.alertsEnabled,
            onCheckedChange = onAlerts,
            actionText = if (state.alertsEnabled) "Turn off alerts" else "Turn on alerts",
        )
    }
}

@Composable
private fun QrShortcutCard(title: String, subtitle: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.widthIn(min = 100.dp),
        shape = RoundedCornerShape(22.dp),
        color = colors.surfaceContainerLowest,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(colors.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(KinrillIcons.QrCode, contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.size(16.dp))
            }
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---- Activity Page ----

@Composable
private fun ActivityPageContent(
    state: WalletUiState,
    activity: List<FamilyReceipt>,
    activityReceipts: List<FamilyReceipt>,
    activityMember: String?,
    activityAllowance: String?,
    onClearFilters: () -> Unit,
    onClearAllowanceFilter: () -> Unit,
    onSelectMemberFilter: (String) -> Unit,
    onOpenSentRequest: (String) -> Unit,
    onOpenReceipt: (String) -> Unit,
    onRefresh: () -> Unit,
    onLoadOlderActivity: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
        Title("Activity", "Receipts on Solana Devnet", Modifier.weight(1f))
        if (state.family != null || state.submittedReceipts.isNotEmpty()) {
            FilledTonalButton(onClick = onRefresh, enabled = !state.activityLoading) { Text("Refresh") }
        }
    }

    if (state.sentPaymentRequests.isNotEmpty()) {
        SentPaymentRequestList(state.sentPaymentRequests, onOpenSentRequest)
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

    if (members.isNotEmpty() || allowanceFilter != null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = memberFilter == null && allowanceFilter == null,
                onClick = onClearFilters,
                label = { Text("All activity") },
                shape = if (memberFilter == null && allowanceFilter == null) CircleShape else RoundedCornerShape(12.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.primaryContainer,
                    selectedLabelColor = colors.onPrimaryContainer,
                ),
            )
            if (allowanceFilter != null) {
                FilterChip(
                    selected = true,
                    onClick = onClearAllowanceFilter,
                    label = { Text("Allowance ${shorten(allowanceFilter)}") },
                    shape = CircleShape,
                )
            }
            members.forEach { member ->
                val selected = memberFilter == member
                FilterChip(
                    selected = selected,
                    onClick = { onSelectMemberFilter(member) },
                    label = { Text(if (member == state.address) "Your wallet" else shorten(member)) },
                    shape = if (selected) CircleShape else RoundedCornerShape(12.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.primaryContainer,
                        selectedLabelColor = colors.onPrimaryContainer,
                    ),
                )
            }
        }
    }

    if (state.activityError || state.activityDetailsIncomplete || receipts.isEmpty()) {
        ExpressiveCard {
            when {
                state.activityError -> Text("Activity could not be loaded. Try again.", color = colors.error)
                state.activityDetailsIncomplete -> Text("Some transaction details are temporarily unavailable.")
                receipts.isEmpty() -> Text(
                    when {
                        state.activityLoading -> "Loading activity…"
                        allowanceFilter != null -> "No loaded transactions for this allowance."
                        memberFilter != null -> "No loaded transactions for this wallet."
                        state.family == null -> "Join a family to see its transactions."
                        else -> "No confirmed family transactions yet."
                    },
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }

    val pendingReceipts = receipts.filter { it.status in setOf("Awaiting confirmation", "Checking wallet submission") }
    val settledReceipts = receipts.filter { it.status !in setOf("Awaiting confirmation", "Checking wallet submission") }

    if (pendingReceipts.isNotEmpty()) {
        Text("In progress", style = MaterialTheme.typography.labelLarge, color = colors.tertiary)
        pendingReceipts.forEach { receipt ->
            ExpressiveCard(
                containerColor = colors.tertiaryContainer,
                contentColor = colors.onTertiaryContainer,
                cornerRadius = 26.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onOpenReceipt(receipt.id) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(colors.surfaceContainerLowest),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExpressiveMorphLoader(size = 24.dp, color = colors.tertiary)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(receipt.title, style = MaterialTheme.typography.titleMedium)
                        val detail = receipt.amountText() ?: receipt.signature?.let(::shorten)
                        Text(listOfNotNull(receipt.status, detail).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }
                }
                ExpressiveIndeterminateWavyProgress(color = colors.tertiary, trackColor = Color.White.copy(alpha = 0.4f))
            }
        }
    }

    if (settledReceipts.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            settledReceipts.forEachIndexed { idx, receipt ->
                val pos = when {
                    settledReceipts.size == 1 -> GroupedPosition.Single
                    idx == 0 -> GroupedPosition.First
                    idx == settledReceipts.lastIndex -> GroupedPosition.Last
                    else -> GroupedPosition.Middle
                }
                SwipeableReceiptRow(receipt, state.address, position = pos) { onOpenReceipt(receipt.id) }
            }
        }
    }

    if (state.activityCursor != null) {
        FilledTonalButton(
            onClick = onLoadOlderActivity,
            enabled = !state.activityLoading && !state.familyAccessLoading,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.activityLoading) "Loading activity…" else "Load older activity")
        }
    }
}

// ---- Shared Building Blocks ----

@Composable
private fun AllowanceFundingPanel(
    funding: AllowanceFunding?,
    refreshing: Boolean,
    canFund: Boolean,
    onFund: (BigInteger) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ExpressiveCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Allowance funding", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (funding != null && funding.shortfall.signum() > 0) {
                ExpressivePill(
                    text = "${usdc(funding.shortfall)} needed",
                    containerColor = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                )
            }
        }
        when {
            funding == null -> Text(
                if (refreshing) "Checking allowance funding…" else "Allowance funding is unavailable.",
                color = colors.onSurfaceVariant,
            )
            funding.authorized.signum() == 0 -> Text("No remaining allowance.", color = colors.onSurfaceVariant)
            else -> {
                Text("${formatAmount(funding.covered)} of ${usdc(funding.authorized)} funded", style = MaterialTheme.typography.bodyMedium)
                val ratio = (funding.covered.toDouble() / funding.authorized.toDouble()).toFloat()
                ExpressiveWavyProgress(
                    progress = ratio,
                    color = if (funding.shortfall.signum() > 0) colors.error else colors.primary,
                    trackColor = if (funding.shortfall.signum() > 0) colors.errorContainer else colors.surfaceContainerHigh,
                )
                Text(
                    "All allowances draw from the same Spending vault.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                if (funding.shortfall.signum() > 0) {
                    if (funding.authorized <= MaxTokenAmount) {
                        Button(onClick = { onFund(funding.shortfall) }, enabled = canFund) { Text("Fund shortfall") }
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
    limit: SpendingLimit,
    chainTime: Long,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    textColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        ExpressiveWavyProgress(progress = fraction, color = color, trackColor = trackColor)
        Text(timing, style = MaterialTheme.typography.bodySmall, color = textColor)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableReceiptRow(
    receipt: FamilyReceipt,
    wallet: String?,
    position: GroupedPosition,
    onOpen: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val dismissState = rememberSwipeToDismissBoxState()
    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onOpen()
            dismissState.snapTo(SwipeToDismissBoxValue.Settled)
        }
    }
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            val shape = groupedCardShape(position)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(colors.primaryContainer)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(KinrillIcons.Share, contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.size(18.dp))
                    Text("View receipt", style = MaterialTheme.typography.labelLarge, color = colors.onPrimaryContainer)
                }
            }
        },
        content = { ReceiptRow(receipt, wallet, position, onOpen) },
    )
}

@Composable
private fun ReceiptRow(
    receipt: FamilyReceipt,
    wallet: String?,
    position: GroupedPosition = GroupedPosition.Single,
    onOpen: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val lower = receipt.title.lowercase(Locale.US)
    val badgeKind = when {
        "supply" in lower || "redeem" in lower || "earn" in lower || "saving" in lower -> BadgeShapeKind.Cookie
        "borrow" in lower || "repay" in lower || "collateral" in lower || "credit" in lower -> BadgeShapeKind.Arch
        "allowance" in lower || "revoke" in lower || "admin" in lower -> BadgeShapeKind.Burst
        else -> BadgeShapeKind.Clover
    }
    val badgeBg = when (badgeKind) {
        BadgeShapeKind.Cookie -> colors.secondaryContainer
        BadgeShapeKind.Arch -> colors.tertiaryContainer
        BadgeShapeKind.Burst -> colors.surfaceContainerHigh
        else -> colors.primaryContainer
    }
    val badgeFg = when (badgeKind) {
        BadgeShapeKind.Cookie -> colors.onSecondaryContainer
        BadgeShapeKind.Arch -> colors.onTertiaryContainer
        BadgeShapeKind.Burst -> colors.onSurface
        else -> colors.onPrimaryContainer
    }
    val badgeIcon = when {
        "fund" in lower || "deposit" in lower -> KinrillIcons.ArrowDownLeft
        badgeKind == BadgeShapeKind.Cookie -> KinrillIcons.EarnFilled
        badgeKind == BadgeShapeKind.Arch -> KinrillIcons.CreditFilled
        badgeKind == BadgeShapeKind.Burst -> KinrillIcons.FamilyFilled
        else -> KinrillIcons.ArrowUpRight
    }

    GroupedSurfaceCard(position = position, onClick = onOpen) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveShapeBadge(badgeKind, badgeBg, badgeFg, size = 42.dp) {
                Icon(badgeIcon, contentDescription = null, modifier = Modifier.size(19.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(receipt.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val detail = receipt.amountText() ?: receipt.signature?.let(::shorten)
                Text(
                    listOfNotNull(receipt.status, detail).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (receipt.status in setOf("Failed", "Expired")) colors.error else colors.onSurface,
                )
                val details = listOfNotNull(
                    receipt.activityWallet?.let { if (it == wallet) "Your wallet" else "Wallet ${shorten(it)}" },
                    receipt.recipient?.let { "To ${shorten(it)}" },
                    receipt.timestampSeconds?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it * 1_000)) },
                )
                if (details.isNotEmpty()) {
                    Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            Icon(KinrillIcons.ChevronRight, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun FamilyAccountRow(
    page: Page,
    badgeKind: BadgeShapeKind,
    badgeBg: Color,
    badgeFg: Color,
    title: String,
    detail: String,
    detailColor: Color,
    badgePill: String?,
    value: String?,
    position: GroupedPosition,
    stackValue: Boolean,
    onClick: (Page) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    GroupedSurfaceCard(position = position, onClick = { onClick(page) }) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveShapeBadge(badgeKind, badgeBg, badgeFg, size = 44.dp) {
                Icon(pageIconVector(page, true), contentDescription = null, modifier = Modifier.size(21.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (badgePill != null) {
                        ExpressivePill(
                            text = badgePill,
                            containerColor = badgeBg,
                            contentColor = badgeFg,
                        )
                    }
                }
                Text(detail, style = MaterialTheme.typography.bodySmall, color = detailColor)
                if (stackValue && value != null) Text(value, style = MaterialTheme.typography.labelLarge)
            }
            if (!stackValue && value != null) {
                Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(KinrillIcons.ChevronRight, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun Title(title: String, detail: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Section(name: String) {
    Text(name, Modifier.semantics { heading() }.padding(vertical = 4.dp), style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun Panel(content: @Composable () -> Unit) {
    ExpressiveCard(cornerRadius = 24.dp, padding = PaddingValues(16.dp)) { content() }
}

@Composable
internal fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
    }
}

internal fun shorten(value: String) = "${value.take(5)}…${value.takeLast(4)}"
internal fun usdc(value: BigInteger, minDecimals: Int = 2) =
    "${formatAmount(value, minimumDecimals = minDecimals)} USDC"

internal fun percent(value: Double) = NumberFormat.getPercentInstance(Locale.US).apply {
    maximumFractionDigits = 2
}.format(value)

// ---- Interactive SOL Stress Test ----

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

    ExpressiveCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("SOL price stress test", style = MaterialTheme.typography.titleMedium)
            history?.let {
                ExpressivePill(
                    text = percent(it.drawdown.negate().toDouble()),
                    containerColor = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                )
            }
        }
        if (history != null) {
            val dates = DateFormat.getDateInstance(DateFormat.MEDIUM)
            Metric("Largest SOL decline in 30 days", percent(history.drawdown.negate().toDouble()))
            InteractiveSolHistoryChart(history = history, usdFormatter = usd)
            Text(
                "${if (history.stale) "Saved history" else "Mainnet history"} · USD · through ${dates.format(Date(history.asOf))}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        } else {
            Text(
                if (state.historyLoading) "Loading SOL price history…" else "SOL price history is temporarily unavailable.",
                color = colors.onSurfaceVariant,
            )
            if (!state.historyLoading && state.family == null) {
                OutlinedButton(onClick = onMarketHistory) { Text("Retry history") }
            }
        }
        if (scenario != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val hasMax = history != null && history.drawdown.signum() > 0
                val total = if (hasMax) 4 else 3
                listOf(10, 30, 50).forEachIndexed { idx, value ->
                    val sel = preset == value || (preset == 0 && history == null && value == 30)
                    ConnectedActionItem("−$value%", idx, total, { preset = value }, selected = sel)
                }
                if (hasMax) {
                    ConnectedActionItem("Largest 30-day decline", 3, 4, { preset = 0 }, selected = preset == 0)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ExpressiveMetricTile("Collateral after shock", display(scenario.collateralUsd), Modifier.weight(1f))
                ExpressiveMetricTile("Estimated liquidation buffer", display(scenario.liquidationBufferUsd), Modifier.weight(1f))
            }
            Text("Risk-adjusted LTV after shock · ${percent(scenario.adjustedLtv.toDouble())}", style = MaterialTheme.typography.bodyMedium)
            scenario.estimatedLiquidationSolUsd?.let {
                Text("Estimated liquidation price · ${display(it)} per SOL", style = MaterialTheme.typography.bodyMedium)
            }
            if (quotes?.stale == true) Text("Using saved market prices.", color = colors.onSurfaceVariant)
            val reference = if (quotes?.displayUsdIn(BigDecimal.ONE, code) == null) "$code reference prices unavailable."
            else "Estimates use $code mainnet reference prices."
            Text(
                "$reference Kamino uses its own oracle for liquidation.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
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

// ---- Refactored Action Sheet (replaces old ActionDialog AlertDialog) ----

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
    val colors = MaterialTheme.colorScheme

    val title = when {
        approvalOnly -> "Request administrator payment"
        initialLimit != null -> "Edit allowance"
        funding -> "Add ${if (nativeSol) "SOL" else "USDC"} to ${vault.replaceFirstChar(Char::uppercase)}"
        else -> action.title
    }

    KinrillModalSheet(
        title = title,
        dismissable = !checkingAllowance,
        onDismiss = { if (!checkingAllowance) onDismiss() },
        headerTrailing = { TextButton(onClick = onDismiss, enabled = !checkingAllowance) { Text("Cancel") } },
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            merchantNote?.let {
                ExpressivePill(it, colors.secondaryContainer, colors.onSecondaryContainer)
            }
            invitationFamily?.let {
                Text("Family vault ${shorten(it)}", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (payment || isLimit || isAdministrator) {
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    label = { Text(if (isAdministrator) "Co-admin wallet" else if (isLimit) "Member wallet" else "Recipient wallet") },
                    singleLine = true,
                    readOnly = checkingAllowance || merchantNote != null || initialLimit != null || invitationFamily != null,
                )
            }
            if (isLimit) {
                OutlinedTextField(
                    value = recipients,
                    onValueChange = { recipients = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    label = { Text("Approved recipient wallets") },
                    supportingText = { Text("Separate addresses with a comma.") },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SpendingPeriod.entries.forEach { item ->
                        FilterChip(
                            selected = item == period,
                            onClick = { period = item },
                            label = { Text(item.label) },
                            shape = if (item == period) CircleShape else RoundedCornerShape(12.dp),
                        )
                    }
                }
                if (ambiguousLimit) Text("Open the specific allowance from the Family page to edit it.", color = colors.error)
                if (replacedLimit != null) {
                    Text(
                        "The replacement starts with the full amount when it takes effect.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (!isAdministrator) {
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    label = { Text(if (nativeSol) "Amount in SOL" else "Amount in USDC") },
                    singleLine = true,
                    readOnly = checkingAllowance || (merchantNote != null && initialAmount.isNotEmpty()),
                )
            }
            if (checkingAllowance) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExpressiveMorphLoader(size = 20.dp)
                    Text("Checking allowance…", style = MaterialTheme.typography.bodySmall)
                }
            }
            currentFailure?.let {
                Text(it.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = colors.error)
            }
            if (action == FamilyAction.WithdrawSol) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    withdrawableSol.keys.forEach { source ->
                        FilterChip(
                            selected = source == sourceVault,
                            onClick = { sourceVault = source; amount = "" },
                            label = { Text(source.replaceFirstChar(Char::uppercase)) },
                            shape = if (source == sourceVault) CircleShape else RoundedCornerShape(12.dp),
                        )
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
                Text(
                    "If you request an administrator payment, your wallet address appears in Kinrill’s public Devnet activity when the request is paid.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            if (approvalOnly || (onRequestApproval != null && currentFailure != null)) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.surfaceContainerLowest,
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(creditRequested, enabled = !checkingAllowance, role = Role.Checkbox, onValueChange = { creditRequested = it })
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = creditRequested, onCheckedChange = null, modifier = Modifier.padding(8.dp))
                        Column {
                            Text("Ask to use family credit", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("Administrators decide whether to borrow USDC.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
            if (onRequestApproval != null) {
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !checkingAllowance && address.isNotBlank() && amount.isNotBlank(),
                    onClick = {
                        onRequestApproval(buildMap {
                            put("amount", amount)
                            put("recipient", address)
                            if (creditRequested && currentFailure != null) put("creditRequested", "true")
                        })
                    },
                ) { Text("Request administrator payment") }
            }
        }

        Button(
            modifier = Modifier.fillMaxWidth().height(52.dp),
            enabled = !checkingAllowance && (isAdministrator || amount.isNotBlank()) &&
                (!(payment || isLimit || isAdministrator) || address.isNotBlank()) &&
                (!isLimit || recipients.isNotBlank()) && !ambiguousLimit,
            onClick = {
                onSubmit(buildMap {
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
                })
            },
        ) { Text(if (approvalOnly) "Sign and send" else "Review") }
    }
}
