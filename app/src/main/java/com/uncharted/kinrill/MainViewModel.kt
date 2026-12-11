package com.uncharted.kinrill

import android.app.Application
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.funkatronics.encoders.Base58
import com.solanamobile.seekerconnect.DappIdentity
import com.solanamobile.seekerconnect.SeekerConnect
import com.solanamobile.seekerconnect.SeekerConnectConfig
import com.solanamobile.seekerconnect.SeekerConnectException
import com.solanamobile.seekerconnect.SeekerSignAndSendOptions
import com.solanamobile.seekerconnect.WalletAvailability
import com.solanamobile.seekerconnect.android.MwaSeekerLink
import com.solanamobile.seekerconnect.android.SharedPreferencesAuthorizationCache
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogState
import com.uncharted.kinrill.data.FamilyVaultApi
import com.uncharted.kinrill.data.FamilyAlerts
import com.uncharted.kinrill.data.BudgetUpdate
import com.uncharted.kinrill.data.SharedBudgetPlan
import com.uncharted.kinrill.data.EarningsPlanUpdate
import com.uncharted.kinrill.data.cacheSharedBudget
import com.uncharted.kinrill.data.cachedSharedBudget
import com.uncharted.kinrill.data.MarketPrices
import com.uncharted.kinrill.data.MonthlySpending
import com.uncharted.kinrill.data.DefaultMonthlyBudget
import com.uncharted.kinrill.data.DefaultReferenceCurrency
import com.uncharted.kinrill.data.monthlyBudget
import com.uncharted.kinrill.data.earningsSharePercent
import com.uncharted.kinrill.data.ReceivedPaymentRequests
import com.uncharted.kinrill.data.PaymentInboxAccessDenied
import com.uncharted.kinrill.data.PaymentInboxAlerts
import com.uncharted.kinrill.data.SentPaymentRequests
import com.uncharted.kinrill.data.ReserveLiquidity
import com.uncharted.kinrill.data.ReserveLiquidityMaxAgeMillis
import com.uncharted.kinrill.data.WalletFunds
import com.uncharted.kinrill.data.referenceCurrency
import com.uncharted.kinrill.data.solanaAddress
import com.uncharted.kinrill.data.SavedFamilies
import com.uncharted.kinrill.data.SavedFamily
import com.uncharted.kinrill.data.SubmittedTransaction
import com.uncharted.kinrill.data.SubmittedTransactions
import com.uncharted.kinrill.data.SubmissionOutcome
import com.uncharted.kinrill.data.SubmissionRecovery
import com.uncharted.kinrill.data.SubmissionHandoffBlocked
import com.uncharted.kinrill.domain.Devnet
import com.uncharted.kinrill.domain.FamilyAction
import com.uncharted.kinrill.domain.FamilyLink
import com.uncharted.kinrill.domain.FamilyAlertPage
import com.uncharted.kinrill.domain.FamilyProposal
import com.uncharted.kinrill.domain.FamilyReceipt
import com.uncharted.kinrill.domain.ReceiptAsset
import com.uncharted.kinrill.domain.IncomingLink
import com.uncharted.kinrill.domain.InboxAccess
import com.uncharted.kinrill.domain.MaxTokenAmount
import com.uncharted.kinrill.domain.PaymentApproval
import com.uncharted.kinrill.domain.PaymentRequestPhase
import com.uncharted.kinrill.domain.PaymentRequestStatus
import com.uncharted.kinrill.domain.ReceivedPaymentRequest
import com.uncharted.kinrill.domain.SentPaymentCheck
import com.uncharted.kinrill.domain.SentPaymentRequest
import com.uncharted.kinrill.domain.AllowancePaymentFailure
import com.uncharted.kinrill.domain.walletMessageSignature
import com.uncharted.kinrill.domain.SavingsEarnings
import com.uncharted.kinrill.domain.SavingsReceipt
import com.uncharted.kinrill.domain.SolDecimals
import com.uncharted.kinrill.domain.SolHistory
import com.uncharted.kinrill.domain.SpendingLimit
import com.uncharted.kinrill.domain.SpendingPeriod
import com.uncharted.kinrill.domain.TransactionReview
import com.uncharted.kinrill.domain.TransactionIntent
import com.uncharted.kinrill.domain.UsdcDecimals
import com.uncharted.kinrill.domain.formatAmount
import com.uncharted.kinrill.domain.parseAmount
import com.uncharted.kinrill.domain.recoveryOperationKey
import com.uncharted.kinrill.domain.settlementPayments
import com.uncharted.kinrill.domain.SettlementContributions
import com.uncharted.kinrill.domain.verifyWalletTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger

data class PendingLinkUi(
    val title: String,
    val detail: String,
    val connecting: Boolean = false,
    val checking: Boolean = false,
    val retryable: Boolean = false,
    val memberReply: FamilyLink? = null,
)

data class WalletUiState(
    val address: String? = null,
    val accounts: List<String> = emptyList(),
    val walletSetupRequired: Boolean = false,
    val walletFunds: WalletFunds? = null,
    val walletFundsLoading: Boolean = false,
    val family: String? = null,
    val priceSnapshot: MarketPrices? = null,
    val referenceCurrency: String = DefaultReferenceCurrency,
    val solHistory: SolHistory? = null,
    val historyLoading: Boolean = false,
    val reserveLiquidity: Map<String, ReserveLiquidity> = emptyMap(),
    val liquidityLoading: Boolean = false,
    val spending: BigInteger? = null,
    val savings: BigInteger? = null,
    val collateral: BigInteger? = null,
    val debt: BigInteger? = null,
    val savingsSupplied: BigInteger? = null,
    val earnings: SavingsEarnings? = null,
    val earningsSharePercent: Int? = null,
    val earningsShareRevision: Long? = null,
    val creditUsdc: BigInteger? = null,
    val savingsSol: BigInteger? = null,
    val creditSol: BigInteger? = null,
    val liquidSol: BigInteger? = null,
    val market: JSONObject? = null,
    val limits: List<SpendingLimit> = emptyList(),
    val admin: Boolean = false,
    val administrators: List<String> = emptyList(),
    val familyAccessLoading: Boolean = false,
    val chainTime: Long = 0,
    val receipts: List<FamilyReceipt> = emptyList(),
    val activityDetailsIncomplete: Boolean = false,
    val activityCursor: String? = null,
    val activityLoading: Boolean = false,
    val activityError: Boolean = false,
    val browsedOlderActivity: Boolean = false,
    val settlementContributions: SettlementContributions? = null,
    val settlementContributionsLoading: Boolean = false,
    val submittedReceipts: List<FamilyReceipt> = emptyList(),
    val review: TransactionReview? = null,
    val allowancePaymentFailure: AllowancePaymentFailure? = null,
    val proposals: List<FamilyProposal> = emptyList(),
    val approvalThreshold: Int = 1,
    val approvalToShare: String? = null,
    val paymentRequests: List<ReceivedPaymentRequest> = emptyList(),
    val sharedPaymentRequests: List<ReceivedPaymentRequest> = emptyList(),
    val paymentInboxEnabled: Boolean = false,
    val paymentInboxLoading: Boolean = false,
    val paymentInboxError: Boolean = false,
    val paymentRequestAlertsEnabled: Boolean = false,
    val sentPaymentRequests: List<SentPaymentRequest> = emptyList(),
    val sentPaymentCheck: SentPaymentCheck? = null,
    val pendingPaymentRequestIds: Set<String> = emptySet(),
    val incomingPaymentRequestId: String? = null,
    val alertsEnabled: Boolean = false,
    val alertPage: FamilyAlertPage? = null,
    val budget: BigInteger = DefaultMonthlyBudget,
    val budgetRevision: Long = 0,
    val monthlySpending: MonthlySpending? = null,
    val monthlySpendingLoading: Boolean = false,
    val isLoading: Boolean = false,
    val message: String? = null,
    val incoming: FamilyLink? = null,
    val pendingLink: PendingLinkUi? = null,
    val savedFamilies: List<SavedFamily> = emptyList(),
)

class MainViewModel(application: Application, private val savedState: SavedStateHandle) : AndroidViewModel(application) {
    val dialogs = SeekerConnectDialogState()
    private val preferences = application.getSharedPreferences("familyvault", android.content.Context.MODE_PRIVATE)
    private val api = FamilyVaultApi()
    private var familyRefreshRequest: Job? = null
    private var olderActivityRequest: Job? = null
    private var settlementContributionsRequest: Job? = null
    private var walletFundsRequest: Job? = null
    private val submissions = SubmittedTransactions(preferences)
    private val families = SavedFamilies(preferences)
    private val paymentInbox = ReceivedPaymentRequests(preferences)
    private val sentPayments = SentPaymentRequests(preferences)
    private var sentPaymentLookup: Job? = null
    private val checkingSubmissions = mutableSetOf<String>()
    private val walletHandoffs = mutableSetOf<String>()
    private var receiptTrackingActive = false
    private var pendingLink = savedState.get<String>(PendingLinkKey)?.let { raw ->
        runCatching { IncomingLink.parse(raw) }.getOrNull()
    }
    private var lastLinkAttempt: LinkAttempt? = null
    private var checkingLink = false
    private var pendingAlertPermission: AlertPermissionRequest? = null
    private var boundWallet = false
    private val seekerConnect = SeekerConnect(
        SeekerConnectConfig(
            identity = DappIdentity(application.getString(R.string.app_name), BuildConfig.IDENTITY_URL, "wallet-icon.webp"),
            chain = Devnet,
        ),
        MwaSeekerLink(application),
        SharedPreferencesAuthorizationCache(application),
        dialogs,
    )

    private val _uiState = MutableStateFlow(WalletUiState(
        budget = preferences.monthlyBudget(null),
        referenceCurrency = savedReferenceCurrency(null),
    ))
    val uiState: StateFlow<WalletUiState> = _uiState.asStateFlow()

    init {
        seekerConnect.authorization.onEach { authorization ->
            val accounts = authorization?.accounts?.map { it.address }.orEmpty()
            val saved = preferences.getString("active-wallet", null)
            bindWallet(accounts, accounts.firstOrNull { it == saved } ?: accounts.firstOrNull())
        }.launchIn(viewModelScope)
        viewModelScope.launch { seekerConnect.restore() }
        resolvePendingLink()
    }

    fun connect(host: ComponentActivity) {
        host.lifecycleScope.launch {
            perform {
                if (seekerConnect.walletAvailability() == WalletAvailability.NONE) {
                    _uiState.update { it.copy(walletSetupRequired = true) }
                } else seekerConnect.connect(host)
            }
        }
    }

    fun dismissWalletSetup() = _uiState.update { it.copy(walletSetupRequired = false) }

    fun disconnect() {
        viewModelScope.launch { perform { seekerConnect.disconnect() } }
    }

    fun switchWallet(address: String) {
        val current = _uiState.value
        if (address == current.address || address !in current.accounts) return
        preferences.edit().putString("active-wallet", address).apply()
        bindWallet(current.accounts, address)
    }

    private fun bindWallet(accounts: List<String>, address: String?) {
        val state = _uiState.value
        if (boundWallet && state.address == address) {
            _uiState.update { it.copy(accounts = accounts) }
            resolvePendingLink()
            return
        }
        boundWallet = true
        walletFundsRequest?.cancel()
        sentPaymentLookup?.cancel()
        olderActivityRequest?.cancel()
        settlementContributionsRequest?.cancel()
        val family = address?.let(families::current)
        val sharedBudget = preferences.cachedSharedBudget(family)
        val savedFamilies = address?.let(families::list).orEmpty()
        _uiState.update {
            it.copy(address = address, accounts = accounts, family = family, savedFamilies = savedFamilies, spending = null, savings = null,
                walletFunds = null, walletFundsLoading = false,
                referenceCurrency = savedReferenceCurrency(address),
                collateral = null, debt = null, review = null, allowancePaymentFailure = null, limits = emptyList(),
                message = null,
                admin = false, administrators = emptyList(), market = null,
                receipts = emptyList(), submittedReceipts = emptyList(), activityDetailsIncomplete = false, proposals = emptyList(), approvalThreshold = 1,
                activityCursor = null, activityLoading = false, activityError = false, browsedOlderActivity = false,
                settlementContributions = null, settlementContributionsLoading = false,
                incoming = null, approvalToShare = null, paymentRequests = emptyList(), pendingPaymentRequestIds = emptySet(),
                sharedPaymentRequests = emptyList(), paymentInboxEnabled = false, paymentInboxLoading = false, paymentInboxError = false,
                paymentRequestAlertsEnabled = false,
                sentPaymentRequests = if (address != null && family != null) sentPayments.list(address, family) else emptyList(),
                sentPaymentCheck = null,
                incomingPaymentRequestId = null, budget = sharedBudget?.amount ?: preferences.monthlyBudget(family),
                budgetRevision = sharedBudget?.revision ?: 0,
                earningsSharePercent = preferences.earningsSharePercent(family), earningsShareRevision = null,
                monthlySpending = null, monthlySpendingLoading = false, familyAccessLoading = false, chainTime = 0,
                alertsEnabled = false, alertPage = null,
                savingsSupplied = null, earnings = null, creditUsdc = null, savingsSol = null, creditSol = null, liquidSol = null)
        }
        refresh()
        resolvePendingLink()
    }

    fun refresh() {
        _uiState.value.address?.let(::resumeSubmissions)
        refreshWalletFunds()
        viewModelScope.launch {
            val snapshot = runCatching { api.prices() }.getOrNull()
            _uiState.update { it.copy(priceSnapshot = snapshot ?: it.priceSnapshot?.copy(stale = true)) }
        }
        familyRefreshRequest?.cancel()
        olderActivityRequest?.cancel()
        val state = _uiState.value
        val family = state.family ?: return
        val wallet = state.address ?: return
        _uiState.update { it.copy(familyAccessLoading = true, monthlySpending = null, monthlySpendingLoading = it.admin,
            activityLoading = true, activityError = false) }
        familyRefreshRequest = viewModelScope.launch {
            fun updateFamily(change: (WalletUiState) -> WalletUiState) {
                _uiState.update { if (isActive && it.family == family && it.address == wallet) change(it) else it }
            }
            val data = try {
                api.family(family)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                updateFamily { it.copy(familyAccessLoading = false, monthlySpendingLoading = false, activityLoading = false, message = error.message) }
                return@launch
            }
            val administrators = data.getJSONArray("administrators").strings()
            val admin = wallet in administrators
            val limits = data.getJSONArray("limits").objects().map(::decodeLimit)
            if (!isActive) return@launch
            val alertsEnabled = FamilyAlerts.syncAccess(getApplication(), family, wallet, administrators)
            val requestAlerts = PaymentInboxAlerts.syncAccess(getApplication(), family, wallet, administrators)
            if (!admin) {
                paymentInbox.clearAccess(wallet, family)
                settlementContributionsRequest?.cancel()
            }
            updateFamily { current ->
                current.copy(
                    familyAccessLoading = false, admin = admin, administrators = if (admin) administrators else emptyList(),
                    receipts = if (current.admin == admin) current.receipts else emptyList(),
                    activityCursor = current.activityCursor.takeIf { current.admin == admin },
                    browsedOlderActivity = current.browsedOlderActivity && current.admin == admin,
                    settlementContributions = current.settlementContributions.takeIf { admin },
                    settlementContributionsLoading = current.settlementContributionsLoading && admin,
                    alertsEnabled = admin && alertsEnabled, alertPage = current.alertPage.takeIf { admin },
                    chainTime = data.optLong("chainTime"),
                    paymentRequests = if (admin) current.paymentRequests else emptyList(),
                    sharedPaymentRequests = if (admin) current.sharedPaymentRequests else emptyList(),
                    paymentInboxEnabled = admin && current.paymentInboxEnabled,
                    paymentInboxLoading = admin && current.paymentInboxLoading,
                    paymentInboxError = admin && current.paymentInboxError,
                    paymentRequestAlertsEnabled = admin && requestAlerts,
                    limits = if (admin) limits else limits.filter { it.member == wallet },
                    monthlySpendingLoading = admin,
                    spending = if (admin) data.getString("spending").toBigInteger() else null,
                    savings = if (admin) data.getString("savings").toBigInteger() else null,
                    creditUsdc = if (admin) data.getString("credit").toBigInteger() else null,
                    savingsSol = if (admin) data.optString("savingsSol").toBigIntegerOrNull() else null,
                    creditSol = if (admin) data.optString("creditSol").toBigIntegerOrNull() else null,
                    liquidSol = if (admin) data.getString("liquidSol").toBigInteger() else null,
                    collateral = current.collateral.takeIf { admin }, debt = current.debt.takeIf { admin },
                    savingsSupplied = current.savingsSupplied.takeIf { admin }, market = current.market.takeIf { admin },
                    earnings = current.earnings.takeIf { admin }, approvalThreshold = data.getInt("threshold"),
                    proposals = if (admin) data.getJSONArray("proposals").objects().map { proposal ->
                        FamilyProposal(proposal.getString("index"), proposal.getString("status"),
                            proposal.getJSONArray("approved").strings().toSet(), proposal.getString("description"),
                            proposal.optJSONArray("cancelled")?.strings()?.toSet().orEmpty(),
                            address = proposal.optString("address").takeIf { Regex("[1-9A-HJ-NP-Za-km-z]{32,44}").matches(it) },
                            reviewHash = proposal.optString("reviewHash").takeIf { Regex("[a-f0-9]{64}").matches(it) })
                    } else emptyList(),
                )
            }
            if (admin) {
                launch { refreshPaymentInbox(wallet, family) }
                launch {
                    val overview = runCatching { api.familyBudget(family) }.getOrNull()
                    if (!isActive) return@launch
                    val plan = preferences.cacheSharedBudget(family, overview?.shared)
                    updateFamily { it.withSharedBudget(plan).copy(monthlySpending = overview?.monthly, monthlySpendingLoading = false) }
                }
                launch {
                    val earnings = runCatching { decodeEarnings(api.earnings(family)) }
                        .getOrDefault(SavingsEarnings(false, null, null, null, emptyList()))
                    updateFamily { it.copy(earnings = earnings) }
                }
                launch {
                    val previousRevision = _uiState.value.earningsShareRevision
                    runCatching { api.earningsPlan(family) }.onSuccess { plan ->
                        updateFamily { current ->
                            if (!current.admin || current.earningsShareRevision != previousRevision &&
                                (current.earningsShareRevision ?: 0) > plan.revision) current
                            else current.copy(earningsShareRevision = plan.revision,
                                earningsSharePercent = if (plan.revision == 0L) preferences.earningsSharePercent(family) else plan.percent)
                        }
                    }
                }
                launch {
                    runCatching { api.positions(family) }.onSuccess { positions ->
                        updateFamily {
                            it.copy(collateral = positions.getString("collateral").toBigInteger(),
                                debt = positions.getString("debt").toBigInteger(),
                                savingsSupplied = positions.getString("supplied").toBigInteger(), market = positions)
                        }
                    }
                }
            }
            launch {
                try {
                    val page = readActivityPage(family, wallet.takeUnless { admin })
                    updateFamily {
                        val known = it.receipts.map(FamilyReceipt::id).toSet()
                        val keepOlder = it.browsedOlderActivity && page.receipts.any { receipt -> receipt.id in known }
                        it.copy(receipts = if (keepOlder) (page.receipts + it.receipts).distinctBy(FamilyReceipt::id) else page.receipts,
                            activityCursor = if (keepOlder) it.activityCursor else page.nextCursor,
                            browsedOlderActivity = keepOlder,
                            activityDetailsIncomplete = page.incomplete || keepOlder && it.activityDetailsIncomplete,
                            activityLoading = false)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    updateFamily { it.copy(activityLoading = false, activityError = true) }
                }
            }
        }
    }

    fun loadOlderActivity() {
        val state = _uiState.value
        val family = state.family ?: return
        val wallet = state.address ?: return
        val cursor = state.activityCursor ?: return
        if (state.activityLoading || state.familyAccessLoading) return
        _uiState.update { it.copy(activityLoading = true, activityError = false) }
        olderActivityRequest = viewModelScope.launch {
            fun updatePage(change: (WalletUiState) -> WalletUiState) = _uiState.update {
                if (isActive && it.family == family && it.address == wallet && it.admin == state.admin && it.activityCursor == cursor) change(it) else it
            }
            try {
                val page = readActivityPage(family, wallet.takeUnless { state.admin }, cursor)
                updatePage { it.copy(receipts = (it.receipts + page.receipts).distinctBy(FamilyReceipt::id),
                    activityCursor = page.nextCursor, browsedOlderActivity = true, activityLoading = false,
                    activityDetailsIncomplete = it.activityDetailsIncomplete || page.incomplete, activityError = page.nextCursor == cursor) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                updatePage { it.copy(activityLoading = false, activityError = true) }
            }
        }
    }

    private data class ActivityPage(val receipts: List<FamilyReceipt>, val nextCursor: String?, val incomplete: Boolean)

    private suspend fun readActivityPage(family: String, member: String?, cursor: String? = null): ActivityPage {
        val response = api.activity(family, member, cursor)
        val entries = response.getJSONArray("activity").objects()
        val receipts = entries.map { entry ->
            FamilyReceipt(entry.getString("signature"), entry.getString("title"),
                if (entry.getBoolean("failed")) "Failed" else "Confirmed",
                entry.optString("amount").toBigIntegerOrNull(),
                entry.optString("member").takeIf(String::isNotEmpty), entry.optLong("timestamp").takeIf { it > 0 },
                entry.optString("feePayer").takeIf(String::isNotEmpty), entry.optString("recipient").takeIf(String::isNotEmpty),
                entry.optString("allowance").takeIf(String::isNotEmpty),
                allowances = entry.optJSONArray("allowances")?.let { addresses -> List(addresses.length()) { addresses.getString(it) } }.orEmpty(),
                asset = if (entry.optString("asset") == "SOL") ReceiptAsset.SOL else ReceiptAsset.USDC,
                slot = entry.optLong("slot").takeIf { it > 0 },
                contributor = entry.optString("contributor").takeIf(solanaAddress::matches))
        }.filter { member == null || it.activityWallet == member || it.feePayer == member }
        return ActivityPage(receipts,
            response.optString("nextCursor").takeIf { !response.isNull("nextCursor") && Regex("[A-Za-z0-9_-]{1,1200}").matches(it) },
            response.optBoolean("detailsIncomplete") || entries.any { !it.optBoolean("detailsAvailable", true) })
    }

    fun loadSettlementContributions() {
        val state = _uiState.value
        val family = state.family ?: return
        val wallet = state.address ?: return
        if (!state.admin || state.settlementContributionsLoading) return
        _uiState.update { it.copy(settlementContributions = null, settlementContributionsLoading = true) }
        settlementContributionsRequest = viewModelScope.launch {
            val result = try {
                api.settlementContributions(family)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                SettlementContributions(false, emptyList())
            }
            _uiState.update {
                if (isActive && it.family == family && it.address == wallet && it.admin) {
                    it.copy(settlementContributions = result, settlementContributionsLoading = false)
                } else it
            }
        }
    }

    fun refreshWalletFunds() {
        val state = _uiState.value
        val address = state.address ?: return
        if (state.walletFundsLoading) return
        _uiState.update { it.copy(walletFundsLoading = true) }
        walletFundsRequest = viewModelScope.launch {
            val funds = try {
                api.walletFunds(address)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            _uiState.update {
                if (isActive && it.address == address) it.copy(walletFunds = funds, walletFundsLoading = false) else it
            }
        }
    }

    fun refreshSolHistory() {
        if (_uiState.value.historyLoading) return
        _uiState.update { it.copy(historyLoading = true) }
        viewModelScope.launch {
            try {
                val history = api.solHistory()
                _uiState.update { it.copy(solHistory = history) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _uiState.update { it.copy(solHistory = it.solHistory?.copy(stale = true)) }
            } finally {
                _uiState.update { it.copy(historyLoading = false) }
            }
        }
    }

    fun refreshReserveLiquidity() {
        if (_uiState.value.liquidityLoading) return
        _uiState.update { it.copy(liquidityLoading = true) }
        viewModelScope.launch {
            val fresh = try {
                api.reserveLiquidity()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                emptyMap()
            }
            val now = System.currentTimeMillis()
            _uiState.update { state ->
                val saved = state.reserveLiquidity.filterValues { now - it.fetchedAt <= ReserveLiquidityMaxAgeMillis }
                    .mapValues { (_, market) -> market.copy(stale = true) }
                state.copy(reserveLiquidity = saved + fresh, liquidityLoading = false)
            }
        }
    }

    fun prepare(action: FamilyAction, fields: Map<String, String> = emptyMap()) {
        viewModelScope.launch {
            val state = _uiState.value
            val memberPayment = action == FamilyAction.Pay && !state.admin
            perform(onFailure = { error ->
                if (memberPayment) {
                    val failure = AllowancePaymentFailure(fields["recipient"].orEmpty().trim(), fields["amount"].orEmpty().trim(),
                        error.message ?: "Could not check this payment. Try again.")
                    _uiState.update {
                        if (it.address == state.address && it.family == state.family) it.copy(allowancePaymentFailure = failure) else it
                    }
                } else showError(error)
            }) {
                if (memberPayment) clearAllowancePaymentFailure()
                val wallet = state.address ?: error("Connect a Devnet wallet to continue.")
                check(state.admin || action in setOf(FamilyAction.Create, FamilyAction.Fund, FamilyAction.Pay)) {
                    "Switch to a family administrator wallet for this action."
                }
                if (action == FamilyAction.Limit) fields["family"]?.let { invitedFamily ->
                    check(state.family == invitedFamily) { "Open the invitation reply again to set an allowance for that family." }
                }
                val paymentRequest = fields["approvalId"]?.let { id ->
                    check(action == FamilyAction.DirectPay && id !in state.pendingPaymentRequestIds) { "This request is awaiting confirmation." }
                    state.paymentRequests.firstOrNull { it.id == id && it.approval.family == state.family }
                        ?: error("Open the payment request in this family’s inbox.")
                }
                val actionFields = if (paymentRequest == null) fields else mapOf(
                    "amount" to paymentRequest.approval.amount.toBigDecimal(UsdcDecimals).toPlainString(),
                    "recipient" to paymentRequest.approval.recipient,
                )
                val payload = JSONObject().put("wallet", wallet).put("kind", action.code)
                if (action != FamilyAction.Create) payload.put("family", state.family ?: error("Create or join a family first."))
                paymentRequest?.let { payload.put("approval", it.approval.toJson()).put("trackApproval", true) }
                val settlement = if (action == FamilyAction.Settle) {
                    settlementPayments(JSONArray(actionFields.getValue("settlement")).objects().map { entry ->
                        entry.getString("recipient") to entry.getString("amount")
                    })
                } else emptyList()
                if (settlement.isNotEmpty()) payload.put("payments", JSONArray(settlement.map { entry ->
                    JSONObject().put("recipient", entry.recipient).put("amount", entry.amount.toString())
                }))
                actionFields.forEach { (name, value) ->
                    when (name) {
                        "amount", "recipients", "approval", "approvalId", "settlement", "limits" -> Unit
                        else -> payload.put(name, value.trim())
                    }
                }
                val recipients = actionFields["recipients"]?.split(Regex("[,\\s]+"))?.filter(String::isNotBlank)?.distinct()
                recipients?.let {
                    require(recipients.isNotEmpty()) { "Add at least one approved recipient." }
                    payload.put("recipients", JSONArray(recipients))
                }
                val revokedAllowances = actionFields["limits"]?.split(',')?.toSet().orEmpty()
                if (revokedAllowances.isNotEmpty()) payload.put("limits", JSONArray(revokedAllowances.sorted()))
                val decimals = if (action in setOf(FamilyAction.FundSol, FamilyAction.Collateralize, FamilyAction.Release, FamilyAction.WithdrawSol)) SolDecimals else UsdcDecimals
                val requested = actionFields["amount"]?.let { value ->
                    if (value == "all" && action in setOf(FamilyAction.Redeem, FamilyAction.Release, FamilyAction.Repay)) MaxTokenAmount
                    else parseAmount(value, decimals)
                }
                if (requested != null) payload.put("amount", requested.toString())
                val operation = when (action) {
                    FamilyAction.Supply -> "supply"
                    FamilyAction.Redeem -> "redeem"
                    FamilyAction.Collateralize -> "collateralize"
                    FamilyAction.Release -> "release"
                    FamilyAction.Borrow -> "borrow"
                    FamilyAction.Repay -> "repay"
                    else -> null
                }
                if (operation != null) payload.put("operation", operation)
                val reviewedHash = if (action == FamilyAction.Approve || action == FamilyAction.Execute) {
                    val hash = state.proposals.firstOrNull { it.index == actionFields["index"] }?.reviewHash
                    requireNotNull(hash?.takeIf { it == actionFields["reviewHash"] }) { "Refresh and review the Squads proposal again." }
                } else null
                val prepared = api.prepare(payload)
                check(reviewedHash == null || prepared.optString("reviewHash") == reviewedHash) { "The reviewed Squads proposal changed." }
                check(prepared.getString("cluster") == Devnet && prepared.getString("feePayer") == wallet &&
                    prepared.getString("action") == action.code) { "The API returned a different transaction request." }
                val destinationFamily = prepared.getString("family")
                check(action == FamilyAction.Create || destinationFamily == state.family) { "The family account changed." }
                val member = actionFields["member"]?.trim()
                val recipient = actionFields["recipient"]?.trim()
                val trackedRequestId = prepared.optString("trackedRequestId").takeIf(String::isNotBlank)
                check(trackedRequestId == null || trackedRequestId == paymentRequest?.id) { "The proposal tracks a different payment request." }
                val intent = TransactionIntent(
                    amount = requested, recipient = recipient, vault = actionFields["vault"]?.trim(), member = member,
                    recipients = recipients.orEmpty().toSet(), period = actionFields["period"]?.let(SpendingPeriod::valueOf),
                    allowance = actionFields["limit"]?.trim() ?: state.limits.filter { it.member == member }
                        .map { it.address }.distinct().singleOrNull().takeIf { action == FamilyAction.Limit },
                    activeAllowances = state.limits.filter { recipient != null && it.member == wallet && recipient in it.recipients }
                        .map { it.address }.toSet(),
                    index = actionFields["index"]?.trim()?.toBigInteger(),
                    market = state.market?.optString("market")?.takeIf(String::isNotBlank),
                    threshold = actionFields["currentThreshold"]?.toInt() ?: state.approvalThreshold,
                    withdrawalRate = prepared.optString("withdrawalRate").takeIf { it.length in 1..48 }?.toBigDecimalOrNull(),
                    settlement = settlement,
                    newThreshold = actionFields["newThreshold"]?.toInt(),
                    trackedRequestId = trackedRequestId,
                    toVault = actionFields["toVault"]?.trim(),
                    revokedAllowances = revokedAllowances,
                )
                val description = buildList {
                    add(if (revokedAllowances.isEmpty()) action.title else "Revoke ${revokedAllowances.size} USDC allowances")
                    if (action == FamilyAction.Revoke) {
                        member?.let { add("Member wallet $it") }
                        val removals = revokedAllowances.ifEmpty { setOf(requireNotNull(intent.allowance)) }
                        removals.sorted().forEach { address ->
                            add("Allowance $address")
                            if (member == null) state.limits.filter { it.address == address }.map { it.member }.distinct().sorted()
                                .forEach { add("Wallet losing access $it") }
                        }
                    }
                    if (settlement.isNotEmpty()) {
                        add("You pay rent for any missing recipient USDC accounts when creating the proposal.")
                        settlement.forEach { entry -> add("${formatAmount(entry.amount)} USDC to ${entry.recipient}") }
                    }
                    paymentRequest?.let { add("Signed payment request from ${it.approval.requester}") }
                    if (action in setOf(FamilyAction.AddAdministrator, FamilyAction.RemoveAdministrator, FamilyAction.SetApprovalThreshold)) {
                        val after = intent.newThreshold ?: intent.threshold.coerceAtLeast(2)
                        add("Approvals required now: ${intent.threshold}. Required after the change: $after.")
                        if (state.proposals.any { it.status == "Active" }) add("This change invalidates older proposals still awaiting votes.")
                    }
                    if (action in setOf(FamilyAction.Approve, FamilyAction.Reject, FamilyAction.Cancel, FamilyAction.Execute)) {
                        val index = actionFields.getValue("index")
                        add("Squads proposal #$index")
                        state.proposals.firstOrNull { it.index == index }?.description?.let(::add)
                    }
                    if (action == FamilyAction.ShareYield) add("From Savings to family Spending.")
                    if (action == FamilyAction.Move) {
                        val source = requireNotNull(intent.vault).replaceFirstChar(Char::uppercase)
                        val destination = (intent.toVault ?: "spending").replaceFirstChar(Char::uppercase)
                        add("From $source to $destination")
                        if (intent.toVault != null) add("Your wallet covers rent if the receiving vault needs a USDC token account.")
                    }
                    if (action == FamilyAction.Limit && intent.allowance != null) {
                        add("Replaces allowance ${intent.allowance}. The replacement starts with the full amount when it takes effect.")
                    }
                    requested?.let {
                        if (action == FamilyAction.Repay) {
                            if (it == MaxTokenAmount) {
                                add("Repay the full USDC debt from Credit, including interest accrued by execution.")
                                state.debt?.let { debt -> add("Estimated debt at last refresh: ${formatAmount(debt)} USDC") }
                            } else add("Repay up to ${formatAmount(it)} USDC from Credit.")
                        } else if (it == MaxTokenAmount) add("Amount: the full position")
                        else {
                            val token = if (decimals == SolDecimals) "SOL" else "USDC"
                            if (action == FamilyAction.Redeem || action == FamilyAction.Release) {
                                add("Requested amount: ${formatAmount(it, decimals)} $token")
                                add("The amount received depends on the Kamino collateral exchange rate.")
                            } else if (action == FamilyAction.Supply || action == FamilyAction.Collateralize) {
                                add("Maximum deposit: ${formatAmount(it, decimals)} $token")
                            } else add("Amount: ${formatAmount(it, decimals)} $token")
                        }
                    }
                    listOf("member", "recipient", "recipients", "vault", "period").forEach { key ->
                        if (key != "vault" || action != FamilyAction.Move) {
                            actionFields[key]?.let { add("${key.replaceFirstChar(Char::uppercase)}: $it") }
                        }
                    }
                }.joinToString("\n")
                val review = TransactionReview(action, wallet, destinationFamily, prepared.getString("transaction"),
                    prepared.getString("feeLamports").toBigInteger(), description, prepared.getInt("minContextSlot"),
                    prepared.optString("proposalIndex").takeIf { it.isNotBlank() }, prepared.getLong("lastValidBlockHeight"), intent,
                    paymentRequestId = paymentRequest?.id,
                    feePayerLamportChange = prepared.optString("feePayerLamportChange").toBigIntegerOrNull())
                verifyWalletTransaction(Base64.decode(review.transactionBase64, Base64.DEFAULT), review)
                _uiState.update {
                    if (it.address != wallet || it.family != state.family) it
                    else it.copy(review = review, incoming = null)
                }
            }
        }
    }

    fun approve(host: ComponentActivity) {
        val review = _uiState.value.review ?: return
        host.lifecycleScope.launch {
            perform {
                val wire = Base64.decode(review.transactionBase64, Base64.DEFAULT)
                val verified = verifyWalletTransaction(wire, review)
                val stillValid = try {
                    api.isBlockhashValid(verified.recentBlockhash, review.minimumSlot)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null // The wallet still runs its network preflight when the check is unavailable.
                }
                if (stillValid == false) {
                    _uiState.update {
                        if (it.review === review) it.copy(review = null, message = "The Devnet review expired. Prepare the transaction again.") else it
                    }
                    return@perform
                }
                val state = _uiState.value
                check(state.review === review && state.address == review.wallet &&
                    (review.action == FamilyAction.Create || state.family == review.family)) {
                    "The wallet, family or transaction review changed. Prepare the transaction again."
                }
                review.paymentRequestId?.let { id ->
                    check(state.paymentRequests.any { it.id == id && it.approval.expires > System.currentTimeMillis() / 1000 }) {
                        "This payment request was removed or expired. Open a valid request before signing."
                    }
                }
                val transaction = SubmittedTransaction(null, review.wallet, review.family, state.family,
                    review.action, review.lastValidBlockHeight, review.paymentRequestId,
                    proposalIndex = review.proposalIndex, submittedAt = System.currentTimeMillis() / 1_000,
                    recovery = SubmissionRecovery(verified.messageHash, review.minimumSlot, review.recoveryOperationKey()))
                try {
                    sendFromWallet(host, wire, review, transaction)
                } catch (error: SubmissionHandoffBlocked) {
                    _uiState.update { if (it.review === review) it.copy(review = null, message = error.message) else it }
                }
            }
        }
    }

    private suspend fun sendFromWallet(host: ComponentActivity, wire: ByteArray, review: TransactionReview, transaction: SubmittedTransaction) {
        walletHandoffs += transaction.id
        var tracking = false
        var signature: String? = null
        try {
            tracking = withContext(Dispatchers.IO) { submissions.saveBeforeHandoff(transaction) }
            check(tracking) { "Kinrill could not save the transaction before opening your wallet. Try again." }
            signature = try {
                seekerConnect.signAndSendTransactions(host, listOf(wire),
                    SeekerSignAndSendOptions(minContextSlot = review.minimumSlot, commitment = "confirmed", skipPreflight = false, maxRetries = 2))
                    .singleOrNull()?.takeIf { it.size == 64 }?.let(Base58::encodeToString)
            } catch (error: SeekerConnectException) {
                when (error.code) {
                    SeekerConnectException.Code.NO_WALLET_FOUND, SeekerConnectException.Code.ASSOCIATION_FAILED,
                    SeekerConnectException.Code.AUTHORIZATION_DECLINED, SeekerConnectException.Code.REQUEST_DECLINED -> {
                        submissions.discard(transaction)
                        tracking = false
                        throw error
                    }
                    else -> null
                }
            }
            signature?.let { submissions.save(transaction.copy(signature = it)) }
        } finally {
            walletHandoffs.remove(transaction.id)
            if (tracking) {
                _uiState.update {
                    if (it.review !== review) it else it.copy(review = null, message = if (signature == null) {
                        "The wallet did not return a signature. Check Activity before repeating this operation."
                    } else "Submitted on Devnet. Track confirmation in Activity.")
                }
                resumeSubmissions(review.wallet)
            }
        }
    }

    fun setReceiptTrackingActive(active: Boolean) {
        receiptTrackingActive = active
        if (active) _uiState.value.address?.let(::resumeSubmissions)
    }

    private fun resumeSubmissions(wallet: String) {
        val records = submissions.list(wallet)
        _uiState.update {
            if (it.address != wallet) return@update it
            val visible = records.filter { transaction -> transaction.belongsInActivity(it.family) }
            it.copy(
                submittedReceipts = visible.map(SubmittedTransaction::receipt),
                pendingPaymentRequestIds = visible.filter { it.outcome == null }.mapNotNull { it.paymentRequestId }.toSet(),
                paymentRequests = it.family?.let { family -> paymentInbox.list(wallet, family, it.sharedPaymentRequests) }.orEmpty(),
            )
        }
        if (!receiptTrackingActive || _uiState.value.address != wallet) return
        records.filter { it.outcome == null && it.id !in walletHandoffs && checkingSubmissions.add(it.id) }.forEach { transaction ->
            viewModelScope.launch {
                try {
                    var attempts = 0
                    while (receiptTrackingActive && _uiState.value.address == wallet) {
                        val resolution = try {
                            val signature = transaction.signature
                            if (signature == null) api.recoverReceipt(transaction)
                            else SubmissionOutcome.fromRpc(api.receipt(signature, transaction.lastValidBlockHeight))?.let { it to signature }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            null
                        }
                        if (resolution != null) {
                            val (outcome, signature) = resolution
                            finishSubmission(transaction.copy(signature = signature), outcome)
                            return@launch
                        }
                        delay(if (transaction.signature != null && ++attempts < 12) 1_000 else 5_000)
                    }
                } finally {
                    checkingSubmissions.remove(transaction.id)
                }
            }
        }
    }

    private fun finishSubmission(transaction: SubmittedTransaction, outcome: SubmissionOutcome) {
        val confirmed = outcome == SubmissionOutcome.Confirmed
        if (confirmed) transaction.paymentRequestId?.let { paymentInbox.markHandled(transaction.wallet, transaction.family, it) }
        if (confirmed && transaction.action == FamilyAction.Create) {
            val state = _uiState.value
            val activate = families.current(transaction.wallet) == transaction.previousFamily &&
                (state.address != transaction.wallet || !state.hasOpenAction() && !checkingLink)
            if (activate) chooseFamily(transaction.wallet, transaction.family)
            else rememberFamily(transaction.wallet, transaction.family)
        }
        submissions.finish(transaction, outcome)
        val state = _uiState.value
        if (state.address == transaction.wallet && transaction.belongsInActivity(state.family)) {
            val message = when (outcome) {
                SubmissionOutcome.Failed -> "Devnet rejected the transaction. See Activity for its signature."
                SubmissionOutcome.Expired -> "The window closed with no matching transaction on Devnet. Prepare it again if you still need it."
                SubmissionOutcome.Confirmed -> if (transaction.proposalIndex == null) "Transaction confirmed on Solana Devnet."
                    else "Proposal #${transaction.proposalIndex} created. Open Family to see its approval status."
            }
            _uiState.update { it.copy(message = message) }
            refresh()
        }
    }

    fun dismissReview() {
        _uiState.update { it.copy(review = null) }
        resolvePendingLink()
    }

    fun clearIncoming() {
        _uiState.update { it.copy(incoming = null) }
        resolvePendingLink()
    }

    fun requestApproval(host: ComponentActivity, fields: Map<String, String>) {
        host.lifecycleScope.launch {
            perform {
                val current = _uiState.value
                val family = current.family ?: error("Join a family before requesting a payment.")
                val wallet = current.address ?: error("Connect your wallet first.")
                check(current.limits.any { it.member == wallet }) { "This wallet has no active family allowance." }
                val recipient = fields.getValue("recipient").trim()
                FamilyLink(FamilyLink.Kind.Member, recipient).encode()
                val amount = parseAmount(fields.getValue("amount"), UsdcDecimals)
                val request = PaymentApproval(family, wallet, recipient, amount, sharedWithAdmins = true,
                    creditRequested = fields["creditRequested"] == "true")
                val message = request.message()
                val signedPayload = seekerConnect.signMessages(host, listOf(wallet), listOf(message)).single()
                val signature = walletMessageSignature(message, signedPayload)
                val signed = request.copy(signature = Base58.encodeToString(signature))
                val entry = SentPaymentRequest(signed.id(), signed)
                sentPayments.save(entry)
                val delivered = try {
                    deliverPaymentRequest(entry)
                    true
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    false
                }
                _uiState.update {
                    if (it.address == wallet && it.family == family) {
                        it.copy(approvalToShare = signed.link(), sentPaymentRequests = sentPayments.list(wallet, family),
                            message = if (delivered) "Sent to the family inbox." else "Inbox delivery failed. Share the request link or retry from Activity.")
                    } else it
                }
            }
        }
    }

    fun retryPaymentDelivery(id: String) {
        val entry = _uiState.value.sentPaymentRequests.firstOrNull {
            it.id == id && it.approval.sharedWithAdmins && !it.inboxDelivered && !it.withdrawn
        } ?: return
        viewModelScope.launch {
            perform {
                deliverPaymentRequest(entry)
                val approval = entry.approval
                _uiState.update {
                    if (it.address == approval.requester && it.family == approval.family) {
                        it.copy(sentPaymentRequests = sentPayments.list(approval.requester, approval.family), message = "Sent to the family inbox.")
                    } else it
                }
            }
        }
    }

    private suspend fun deliverPaymentRequest(entry: SentPaymentRequest) {
        check(api.publishApproval(entry.approval) == entry.id) { "The family inbox returned a different payment request." }
        sentPayments.save(entry.copy(inboxDelivered = true))
    }

    fun openPaymentInbox(host: ComponentActivity) {
        val current = _uiState.value
        val wallet = current.address ?: return
        val family = current.family ?: return
        if (!current.admin || current.isLoading || current.paymentInboxLoading) return
        if (paymentInbox.access(wallet, family) != null) {
            viewModelScope.launch { refreshPaymentInbox(wallet, family) }
            return
        }
        host.lifecycleScope.launch {
            perform {
                val grant = InboxAccess(family, wallet)
                val message = grant.message()
                val signed = seekerConnect.signMessages(host, listOf(wallet), listOf(message)).single()
                val access = grant.copy(signature = Base58.encodeToString(walletMessageSignature(message, signed)))
                val requests = api.paymentInbox(access)
                if (_uiState.value.isInboxFor(wallet, family)) {
                    paymentInbox.saveAccess(access)
                    publishInbox(wallet, family, requests, enabled = true)
                }
            }
        }
    }

    fun refreshCurrentPaymentInbox() {
        val state = _uiState.value
        val wallet = state.address ?: return
        val family = state.family ?: return
        val requestAlerts = PaymentInboxAlerts.current(getApplication(), family)?.wallet == wallet
        _uiState.update { if (it.isInboxFor(wallet, family)) it.copy(paymentRequestAlertsEnabled = requestAlerts) else it }
        viewModelScope.launch { refreshPaymentInbox(wallet, family) }
    }

    private suspend fun refreshPaymentInbox(wallet: String, family: String) {
        val state = _uiState.value
        if (!state.isInboxFor(wallet, family) || state.paymentInboxLoading) return
        val access = paymentInbox.access(wallet, family)
        if (access == null) {
            publishInbox(wallet, family, emptyList(), enabled = false)
            return
        }
        _uiState.update { if (it.isInboxFor(wallet, family)) it.copy(paymentInboxLoading = true) else it }
        try {
            publishInbox(wallet, family, api.paymentInbox(access), enabled = true)
        } catch (error: CancellationException) {
            throw error
        } catch (_: PaymentInboxAccessDenied) {
            paymentInbox.clearAccess(wallet, family)
            publishInbox(wallet, family, emptyList(), enabled = false)
        } catch (_: Exception) {
            publishInbox(wallet, family, emptyList(), enabled = true, unavailable = true)
        } finally {
            _uiState.update { if (it.isInboxFor(wallet, family)) it.copy(paymentInboxLoading = false) else it }
        }
    }

    private fun WalletUiState.isInboxFor(wallet: String, family: String) = admin && address == wallet && this.family == family

    private fun publishInbox(
        wallet: String, family: String, shared: List<ReceivedPaymentRequest>, enabled: Boolean, unavailable: Boolean = false,
    ) {
        _uiState.update {
            if (it.isInboxFor(wallet, family)) it.copy(sharedPaymentRequests = shared, paymentInboxEnabled = enabled, paymentInboxError = unavailable,
                paymentRequests = paymentInbox.list(wallet, family, shared)) else it
        }
    }

    fun checkSentPayment(id: String) {
        val state = _uiState.value
        val entry = state.sentPaymentRequests.firstOrNull { it.id == id } ?: return
        sentPaymentLookup?.cancel()
        if (entry.withdrawn) {
            _uiState.update { it.copy(sentPaymentCheck = SentPaymentCheck(id, PaymentRequestStatus(PaymentRequestPhase.Withdrawn, null))) }
            return
        }
        _uiState.update { it.copy(sentPaymentCheck = SentPaymentCheck(id)) }
        sentPaymentLookup = viewModelScope.launch {
            val status = try {
                api.paymentRequestStatus(entry.approval)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                PaymentRequestStatus(PaymentRequestPhase.Unavailable, null)
            }
            if (status.phase == PaymentRequestPhase.Withdrawn) sentPayments.save(entry.copy(withdrawn = true))
            _uiState.update {
                if (it.address == state.address && it.family == state.family && it.sentPaymentCheck?.id == id) {
                    it.copy(sentPaymentCheck = SentPaymentCheck(id, status), sentPaymentRequests =
                        if (status.phase == PaymentRequestPhase.Withdrawn) sentPayments.list(entry.approval.requester, entry.approval.family)
                        else it.sentPaymentRequests)
                } else it
            }
        }
    }

    fun withdrawSentPayment(host: ComponentActivity, id: String) {
        val state = _uiState.value
        val entry = state.sentPaymentRequests.firstOrNull { it.id == id && !it.withdrawn } ?: return
        val request = entry.approval
        if (state.address != request.requester || state.family != request.family || state.isLoading) return
        host.lifecycleScope.launch {
            perform(onFailure = { error ->
                _uiState.update {
                    val check = it.sentPaymentCheck
                    if (it.address == request.requester && it.family == request.family && check?.id == id) {
                        it.copy(sentPaymentCheck = check.copy(withdrawalError = error.message ?: "Could not withdraw this request."))
                    } else it
                }
            }) {
                sentPaymentLookup?.cancel()
                _uiState.update {
                    if (it.sentPaymentCheck?.id == id) it.copy(sentPaymentCheck = it.sentPaymentCheck.copy(withdrawalError = null)) else it
                }
                val message = request.withdrawalMessage()
                val signed = seekerConnect.signMessages(host, listOf(request.requester), listOf(message)).single()
                api.withdrawApproval(request, Base58.encodeToString(walletMessageSignature(message, signed)))
                sentPayments.save(entry.copy(withdrawn = true))
                _uiState.update {
                    if (it.address != request.requester || it.family != request.family) it
                    else it.copy(sentPaymentRequests = sentPayments.list(request.requester, request.family),
                        sentPaymentCheck = SentPaymentCheck(id, PaymentRequestStatus(PaymentRequestPhase.Withdrawn, null)),
                        message = "Payment request withdrawn.")
                }
            }
        }
    }

    fun shareSentPayment(id: String) {
        val state = _uiState.value
        val entry = state.sentPaymentRequests.firstOrNull { it.id == id && !it.withdrawn } ?: return
        if (entry.approval.expires <= System.currentTimeMillis() / 1000) {
            notice("This payment request has expired.")
            return
        }
        _uiState.update { it.copy(approvalToShare = entry.approval.link()) }
    }

    fun dismissApprovals() {
        _uiState.update { it.copy(approvalToShare = null) }
        resolvePendingLink()
    }

    fun clearIncomingPaymentRequest() {
        _uiState.update { it.copy(incomingPaymentRequestId = null) }
    }

    fun declinePaymentRequest(host: ComponentActivity, id: String) {
        val state = _uiState.value
        val wallet = state.address ?: return
        val family = state.family ?: return
        if (!state.admin || state.isLoading || state.familyAccessLoading || id in state.pendingPaymentRequestIds) return
        val approval = state.paymentRequests.firstOrNull { it.id == id && it.approval.family == family }?.approval ?: return
        host.lifecycleScope.launch {
            perform {
                val message = approval.declineMessage(wallet)
                val signed = seekerConnect.signMessages(host, listOf(wallet), listOf(message)).single()
                api.declineApproval(approval, wallet, Base58.encodeToString(walletMessageSignature(message, signed)))
                paymentInbox.markHandled(wallet, family, id)
                _uiState.update {
                    if (!it.isInboxFor(wallet, family)) it
                    else it.copy(paymentRequests = paymentInbox.list(wallet, family, it.sharedPaymentRequests),
                        message = "Payment request declined.")
                }
            }
        }
    }

    fun removePaymentRequest(id: String) {
        val state = _uiState.value
        val wallet = state.address ?: return
        val family = state.family ?: return
        if (!state.admin || id in state.pendingPaymentRequestIds || state.paymentRequests.none { it.id == id }) return
        paymentInbox.remove(wallet, family, id, shared = state.sharedPaymentRequests.any { it.id == id })
        _uiState.update { it.copy(paymentRequests = paymentInbox.list(wallet, family, it.sharedPaymentRequests)) }
    }

    fun setAlerts(enabled: Boolean) {
        val state = _uiState.value
        val family = state.family ?: return
        val wallet = state.address ?: return
        if (!state.admin) return
        FamilyAlerts.setEnabled(getApplication(), family, wallet.takeIf { enabled })
        _uiState.update { it.copy(alertsEnabled = enabled) }
    }

    fun setPaymentRequestAlerts(host: ComponentActivity, enabled: Boolean) {
        val state = _uiState.value
        val family = state.family ?: return
        val wallet = state.address ?: return
        if (!state.admin) return
        if (!enabled) {
            PaymentInboxAlerts.disable(getApplication(), family)
            _uiState.update { if (it.isInboxFor(wallet, family)) it.copy(paymentRequestAlertsEnabled = false) else it }
            return
        }
        host.lifecycleScope.launch {
            perform {
                val unsigned = InboxAccess.forNotifications(family, wallet)
                val message = unsigned.message()
                val signed = seekerConnect.signMessages(host, listOf(wallet), listOf(message)).single()
                val access = unsigned.copy(signature = Base58.encodeToString(walletMessageSignature(message, signed)))
                api.pendingPaymentAlertIds(access)
                if (_uiState.value.isInboxFor(wallet, family)) {
                    PaymentInboxAlerts.enable(getApplication(), access)
                    _uiState.update { it.copy(paymentRequestAlertsEnabled = true) }
                }
            }
        }
    }

    fun beginAlertPermission(paymentRequests: Boolean = false): Boolean {
        val state = _uiState.value
        val family = state.family ?: return false
        val wallet = state.address ?: return false
        if (!state.admin) return false
        pendingAlertPermission = AlertPermissionRequest(wallet, family, paymentRequests)
        return true
    }

    fun finishAlertPermission(host: ComponentActivity, granted: Boolean) {
        val (wallet, family, paymentRequests) = pendingAlertPermission ?: return
        pendingAlertPermission = null
        val state = _uiState.value
        if (granted && state.isInboxFor(wallet, family)) {
            if (paymentRequests) setPaymentRequestAlerts(host, true) else setAlerts(true)
        }
    }

    fun clearAlertPage() = _uiState.update { it.copy(alertPage = null) }

    private fun chooseFamily(wallet: String, address: String) {
        families.remember(wallet, address, activate = true)
        showFamily(wallet, address)
    }

    private fun showFamily(wallet: String, address: String?) {
        val list = families.list(wallet)
        val sharedBudget = preferences.cachedSharedBudget(address)
        sentPaymentLookup?.cancel()
        olderActivityRequest?.cancel()
        settlementContributionsRequest?.cancel()
        _uiState.update {
            if (it.address != wallet) it else it.copy(family = address, savedFamilies = list, limits = emptyList(), spending = null, savings = null, collateral = null,
                debt = null, savingsSupplied = null, earnings = null, creditUsdc = null, savingsSol = null, creditSol = null,
                liquidSol = null, market = null, admin = false, administrators = emptyList(), review = null, incoming = null,
                allowancePaymentFailure = null,
                paymentRequests = emptyList(), pendingPaymentRequestIds = emptySet(), incomingPaymentRequestId = null,
                sharedPaymentRequests = emptyList(), paymentInboxEnabled = false, paymentInboxLoading = false, paymentInboxError = false,
                paymentRequestAlertsEnabled = false,
                sentPaymentRequests = address?.let { sentPayments.list(wallet, it) }.orEmpty(), sentPaymentCheck = null,
                approvalToShare = null, budget = sharedBudget?.amount ?: preferences.monthlyBudget(address),
                budgetRevision = sharedBudget?.revision ?: 0,
                earningsSharePercent = preferences.earningsSharePercent(address), earningsShareRevision = null,
                monthlySpending = null, monthlySpendingLoading = false, familyAccessLoading = false, chainTime = 0,
                receipts = emptyList(), submittedReceipts = emptyList(), activityDetailsIncomplete = false, proposals = emptyList(), approvalThreshold = 1,
                activityCursor = null, activityLoading = false, activityError = false, browsedOlderActivity = false,
                settlementContributions = null, settlementContributionsLoading = false,
                alertsEnabled = false, alertPage = null)
        }
        resolvePendingLink()
    }

    private fun rememberFamily(wallet: String, address: String) {
        families.remember(wallet, address, activate = false)
        publishFamilies(wallet)
    }

    private fun publishFamilies(wallet: String) {
        val list = families.list(wallet)
        _uiState.update { if (it.address == wallet) it.copy(savedFamilies = list) else it }
    }

    fun switchFamily(address: String) {
        val state = _uiState.value
        if (state.family == address || state.savedFamilies.none { it.address == address } || state.hasOpenAction()) return
        runCatching { FamilyLink(FamilyLink.Kind.Family, address).encode() }.onSuccess(::openLink).onFailure(::showError)
    }

    fun renameFamily(name: String) {
        val state = _uiState.value
        val wallet = state.address ?: return
        val family = state.family ?: return
        try {
            families.rename(wallet, family, name)
            publishFamilies(wallet)
        } catch (error: IllegalArgumentException) { showError(error) }
    }

    fun archiveFamily() {
        viewModelScope.launch {
            perform {
                val state = _uiState.value
                val wallet = requireNotNull(state.address)
                val family = requireNotNull(state.family)
                val snapshot = api.family(family)
                check(wallet in snapshot.getJSONArray("administrators").strings()) { "Only a family administrator can archive this vault." }
                check(snapshot.getJSONArray("limits").length() == 0 && snapshot.getJSONArray("proposals").length() == 0 &&
                    submissions.list(wallet).none { it.family == family }) {
                    "Revoke allowances and resolve outstanding transactions before archiving."
                }
                check(listOf("spending", "savings", "credit", "liquidSol").all { snapshot.getString(it).toBigInteger().signum() == 0 }) {
                    "Settle the liquid USDC and SOL balances before archiving."
                }
                val positions = api.positions(family)
                check(listOf("supplied", "collateral", "debt").all { positions.getString(it).toBigInteger().signum() == 0 }) {
                    "Redeem savings, repay debt and release collateral before archiving."
                }
                check(_uiState.value.address == wallet && _uiState.value.family == family) { "The selected vault changed." }
                families.archive(wallet, family)
                FamilyAlerts.setEnabled(getApplication(), family, null)
                PaymentInboxAlerts.disable(getApplication(), family)
                showFamily(wallet, null)
                _uiState.update { it.copy(message = "Vault archived on this device.") }
                refresh()
            }
        }
    }

    fun saveBudget(host: ComponentActivity, rawAmount: String, revision: Long) {
        val amount = try { parseAmount(rawAmount, UsdcDecimals) } catch (error: IllegalArgumentException) {
            showError(error)
            return
        }
        val state = _uiState.value
        val family = state.family
        if (family == null) {
            preferences.edit().putString("budget", amount.toString()).apply()
            _uiState.update { it.copy(budget = amount) }
            return
        }
        val wallet = state.address ?: return
        if (!state.admin) return
        if (revision != state.budgetRevision) {
            notice("The family budget changed. Open the budget again before saving.")
            return
        }
        host.lifecycleScope.launch {
            perform(onFailure = { error -> showError(error); refresh() }) {
                val update = BudgetUpdate(family, wallet, amount, revision, System.currentTimeMillis() / 1000 + 300)
                val message = update.message()
                val signedPayload = seekerConnect.signMessages(host, listOf(wallet), listOf(message)).single()
                val signature = Base58.encodeToString(walletMessageSignature(message, signedPayload))
                val current = _uiState.value
                check(current.address == wallet && current.family == family) { "The active wallet or family changed. Open the budget again." }
                val plan = preferences.cacheSharedBudget(family, api.saveBudgetPlan(update, signature))
                _uiState.update {
                    if (it.address == wallet && it.family == family) it.withSharedBudget(plan).copy(message = "Shared monthly budget saved.") else it
                }
            }
        }
    }

    private fun WalletUiState.withSharedBudget(plan: SharedBudgetPlan?): WalletUiState =
        if (plan != null && plan.revision >= budgetRevision) copy(budget = plan.amount, budgetRevision = plan.revision) else this

    fun saveReferenceCurrency(code: String) {
        val state = _uiState.value
        if (referenceCurrency(code) == null || (code != DefaultReferenceCurrency && state.priceSnapshot?.fiatPrices?.containsKey(code) != true)) return
        preferences.edit().putString(referenceCurrencyKey(state.address), code).apply()
        _uiState.update { it.copy(referenceCurrency = code) }
    }

    fun saveEarningsShare(host: ComponentActivity, percent: Int?, revision: Long) {
        val state = _uiState.value
        val family = state.family ?: return
        val wallet = state.address ?: return
        if (!state.admin || (percent != null && percent !in 0..100)) return
        if (revision != state.earningsShareRevision) {
            notice("Load the current family earnings split before saving.")
            return
        }
        host.lifecycleScope.launch {
            perform(onFailure = { error -> showError(error); refresh() }) {
                val update = EarningsPlanUpdate(family, wallet, percent, revision, System.currentTimeMillis() / 1000 + 300)
                val message = update.message()
                val signed = seekerConnect.signMessages(host, listOf(wallet), listOf(message)).single()
                val signature = Base58.encodeToString(walletMessageSignature(message, signed))
                val current = _uiState.value
                check(current.address == wallet && current.family == family && current.admin) { "Reopen the earnings planner with the family administrator wallet." }
                val plan = api.saveEarningsPlan(update, signature)
                check(plan.percent == percent && plan.revision == revision + 1) { "The saved earnings split does not match the review." }
                _uiState.update {
                    if (it.address == wallet && it.family == family && it.admin && (it.earningsShareRevision ?: 0) <= plan.revision) {
                        it.copy(earningsSharePercent = plan.percent, earningsShareRevision = plan.revision, message = "Shared earnings split saved.")
                    } else it
                }
            }
        }
    }

    private fun savedReferenceCurrency(wallet: String?): String {
        val selected = preferences.getString(referenceCurrencyKey(wallet), null) ?: preferences.getString(referenceCurrencyKey(null), null)
        return selected?.takeIf { referenceCurrency(it) != null } ?: DefaultReferenceCurrency
    }

    private fun referenceCurrencyKey(wallet: String?) = if (wallet == null) "reference-currency" else "reference-currency:$wallet"

    fun openLink(url: String) {
        try {
            val request = IncomingLink.parse(url)
            if (request == pendingLink && checkingLink) return
            pendingLink = request
            savedState[PendingLinkKey] = url.trim()
            _uiState.update { it.copy(message = null) }
            if (checkingLink) setLinkState(PendingLinkUi(request.title, "Waiting for the previous check to finish…", checking = true))
            retryLink()
        } catch (error: Exception) { showError(error) }
    }

    fun retryLink() {
        lastLinkAttempt = null
        resolvePendingLink()
    }

    fun dismissPendingLink() {
        pendingLink = null
        lastLinkAttempt = null
        savedState.remove<String>(PendingLinkKey)
        _uiState.update { it.copy(pendingLink = null) }
    }

    private fun resolvePendingLink() {
        val request = pendingLink ?: return
        val state = _uiState.value
        val wallet = state.address
        if (checkingLink) return
        if (wallet == null) {
            setLinkState(PendingLinkUi(request.title, "Connect a wallet to continue.", connecting = true))
            return
        }
        if (request.needsCurrentFamily && state.family == null) {
            setLinkState(PendingLinkUi(request.title, "Create or join a family to open this code."))
            return
        }
        if (state.hasOpenAction()) {
            setLinkState(PendingLinkUi(request.title, "Finish the current action to open this code."))
            return
        }
        val attempt = LinkAttempt(request, wallet, state.family)
        if (attempt == lastLinkAttempt) return
        lastLinkAttempt = attempt
        checkingLink = true
        setLinkState(PendingLinkUi(request.title, "Checking family access…", checking = true))
        viewModelScope.launch {
            try {
                val family = when (request) {
                    is IncomingLink.Approval -> request.request.family
                    is IncomingLink.Alert -> request.family
                    is IncomingLink.Code -> request.family ?: requireNotNull(attempt.family)
                }
                val data = api.family(family)
                val administrators = data.getJSONArray("administrators").strings()
                val administrator = wallet in administrators
                val limits = data.getJSONArray("limits").objects()
                val member = limits.any { it.getString("member") == wallet }
                val receivedPayment = when (request) {
                    is IncomingLink.Approval -> {
                        check(administrator) { "Switch to an administrator wallet for this family." }
                        val verified = api.verifyApproval(request.request.toJson())
                        ReceivedPaymentRequest(verified.getString("id"), request.request)
                    }
                    is IncomingLink.Alert -> {
                        if (isCurrent(attempt) && !administrator) {
                            FamilyAlerts.syncAccess(getApplication(), family, wallet, administrators)
                            if (family == attempt.family) {
                                _uiState.update {
                                    it.copy(admin = false, administrators = emptyList(), alertsEnabled = false, alertPage = null)
                                }
                                refresh()
                            }
                        }
                        check(administrator) { "Switch to a current administrator wallet to open this family alert." }
                        null
                    }
                    is IncomingLink.Code -> {
                        when (request.link.kind) {
                            FamilyLink.Kind.Member -> check(administrator) { "Switch to an administrator wallet to set an allowance." }
                            FamilyLink.Kind.Family -> if (!administrator && !member) {
                                if (isCurrent(attempt)) {
                                    setLinkState(PendingLinkUi(
                                        request.title,
                                        "Share your wallet with the family administrator. Once they set an allowance for you, try again.",
                                        retryable = true,
                                        memberReply = FamilyLink(FamilyLink.Kind.Member, wallet, targetFamily = family),
                                    ))
                                }
                                return@launch
                            }
                            FamilyLink.Kind.Pay -> check(administrator || member) { "Switch to an administrator or a wallet with an allowance." }
                        }
                        null
                    }
                }
                if (!isCurrent(attempt)) return@launch
                if (_uiState.value.hasOpenAction()) {
                    lastLinkAttempt = null
                    return@launch
                }
                val memberLimits = if (request is IncomingLink.Code && request.link.kind == FamilyLink.Kind.Member) {
                    limits.map(::decodeLimit)
                } else null
                val newRequestId = receivedPayment?.takeIf { paymentInbox.receive(wallet, it) }?.id
                dismissPendingLink()
                val changedFamily = family != _uiState.value.family
                if (changedFamily) chooseFamily(wallet, family)
                if (changedFamily || request is IncomingLink.Alert) refresh()
                _uiState.update {
                    val access = it.copy(admin = administrator, administrators = if (administrator) administrators else emptyList(),
                        approvalThreshold = data.getInt("threshold"))
                    when (request) {
                        is IncomingLink.Approval -> access.copy(paymentRequests = paymentInbox.list(wallet, family, it.sharedPaymentRequests),
                            incomingPaymentRequestId = newRequestId,
                            message = if (newRequestId == null) "A proposal was already created for this request." else null)
                        is IncomingLink.Alert -> access.copy(alertPage = request.page)
                        is IncomingLink.Code -> if (request.link.kind == FamilyLink.Kind.Family) {
                            access.copy(message = "Family account opened.")
                        } else access.copy(incoming = request.link, limits = memberLimits ?: access.limits)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (isCurrent(attempt)) {
                    if (_uiState.value.hasOpenAction()) lastLinkAttempt = null
                    else setLinkState(PendingLinkUi(request.title,
                        error.message ?: "Could not check family access. Try again.", retryable = true))
                }
            } finally {
                checkingLink = false
                resolvePendingLink()
            }
        }
    }

    private fun WalletUiState.hasOpenAction() =
        isLoading || review != null || approvalToShare != null || incoming != null

    private fun isCurrent(attempt: LinkAttempt): Boolean {
        val state = _uiState.value
        return pendingLink === attempt.request && state.address == attempt.wallet && state.family == attempt.family
    }

    private fun setLinkState(value: PendingLinkUi) = _uiState.update { it.copy(pendingLink = value) }

    fun dismissMessage() = _uiState.update { it.copy(message = null) }

    fun clearAllowancePaymentFailure() = _uiState.update { it.copy(allowancePaymentFailure = null) }

    fun notice(text: String) = _uiState.update { it.copy(message = text) }

    private suspend fun perform(onFailure: (Exception) -> Unit = ::showError, action: suspend () -> Unit) {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, message = null) }
        try { action() } catch (error: CancellationException) {
            throw error
        } catch (error: SeekerConnectException) {
            _uiState.update { it.copy(message = "Wallet: ${error.code}") }
        } catch (error: Exception) { onFailure(error) } finally {
            _uiState.update { it.copy(isLoading = false) }
            resolvePendingLink()
        }
    }

    private fun showError(error: Throwable) {
        _uiState.update { it.copy(message = error.message ?: "Kinrill could not complete that action.") }
    }
}

private const val PendingLinkKey = "pending-family-link"
private data class LinkAttempt(val request: IncomingLink, val wallet: String, val family: String?)
private data class AlertPermissionRequest(val wallet: String, val family: String, val paymentRequests: Boolean)

private fun JSONArray.strings() = (0 until length()).map(::getString)
private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)

private fun decodeEarnings(data: JSONObject) = SavingsEarnings(
    data.getBoolean("complete"), data.optString("available").toBigIntegerOrNull(),
    data.optString("realized").toBigIntegerOrNull(), data.optString("principal").toBigIntegerOrNull(),
    data.getJSONArray("receipts").objects().map { receipt ->
        SavingsReceipt(receipt.getString("kind"), receipt.getString("signature"),
            receipt.optLong("timestamp").takeIf { it > 0 }, receipt.getString("amount").toBigInteger(),
            receipt.optString("earnings").toBigIntegerOrNull())
    },
    shared = data.optString("shared").toBigIntegerOrNull(),
)

private fun decodeLimit(value: JSONObject) = SpendingLimit(
    address = value.getString("address"), member = value.getString("member"),
    recipients = value.getJSONArray("destinations").strings().toSet(),
    amount = value.getString("amount").toBigInteger(), remaining = value.getString("remaining").toBigInteger(),
    period = SpendingPeriod.valueOf(value.getString("period")), lastReset = value.getLong("lastReset"),
)
