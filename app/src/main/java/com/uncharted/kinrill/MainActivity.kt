package com.uncharted.kinrill

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.uncharted.kinrill.ui.FamilyVaultScreen
import com.uncharted.kinrill.ui.theme.FamilyVaultTheme
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogs

class MainActivity : ComponentActivity() {
    private val controller by lazy {
        androidx.lifecycle.ViewModelProvider(this)[MainViewModel::class.java]
    }
    private val alertPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        controller.finishAlertPermission(this, granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openIntentLink(intent)
        setContent {
            FamilyVaultTheme {
                val model: MainViewModel = viewModel()
                val state by model.uiState.collectAsStateWithLifecycle()
                FamilyVaultScreen(
                    state = state,
                    onConnect = { model.connect(this) },
                    onDisconnect = model::disconnect,
                    onSwitchWallet = model::switchWallet,
                    onSwitchFamily = model::switchFamily,
                    onRenameFamily = model::renameFamily,
                    onArchiveFamily = model::archiveFamily,
                    onRefresh = model::refresh,
                    onLoadOlderActivity = model::loadOlderActivity,
                    onLoadSettlementContributions = model::loadSettlementContributions,
                    onRefreshWalletFunds = model::refreshWalletFunds,
                    onDismissWalletSetup = model::dismissWalletSetup,
                    onBudget = { amount, revision -> model.saveBudget(this, amount, revision) },
                    onSaveEarningsShare = { percent, revision -> model.saveEarningsShare(this, percent, revision) },
                    onReferenceCurrency = model::saveReferenceCurrency,
                    onOpenCode = model::openLink,
                    onRetryLink = model::retryLink,
                    onDismissLink = model::dismissPendingLink,
                    onScanCode = { scanCode(model) },
                    onDismissMessage = model::dismissMessage,
                    onPrepare = model::prepare,
                    onApprove = { model.approve(this) },
                    onMarketHistory = model::refreshSolHistory,
                    onReserveLiquidity = model::refreshReserveLiquidity,
                    onCancelReview = model::dismissReview,
                    onClearAllowancePaymentFailure = model::clearAllowancePaymentFailure,
                    onClearIncoming = model::clearIncoming,
                    onRequestApproval = { model.requestApproval(this, it) },
                    onCheckSentPayment = model::checkSentPayment,
                    onRetryPaymentDelivery = model::retryPaymentDelivery,
                    onWithdrawSentPayment = { model.withdrawSentPayment(this, it) },
                    onShareSentPayment = model::shareSentPayment,
                    onOpenPaymentInbox = { model.openPaymentInbox(this) },
                    onRefreshPaymentInbox = model::refreshCurrentPaymentInbox,
                    onDismissApprovals = model::dismissApprovals,
                    onClearIncomingPaymentRequest = model::clearIncomingPaymentRequest,
                    onDeclinePaymentRequest = { model.declinePaymentRequest(this, it) },
                    onRemovePaymentRequest = model::removePaymentRequest,
                    onAlerts = { setAlerts(it) },
                    onPaymentRequestAlerts = { setAlerts(it, paymentRequests = true) },
                    onAlertOpened = model::clearAlertPage,
                )
                SeekerConnectDialogs(model.dialogs)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        controller.setReceiptTrackingActive(true)
    }

    override fun onStop() {
        controller.setReceiptTrackingActive(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openIntentLink(intent)
    }

    private fun openIntentLink(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) intent.dataString?.let(controller::openLink)
    }

    private fun scanCode(model: MainViewModel) {
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build()
        GmsBarcodeScanning.getClient(this, options).startScan()
            .addOnSuccessListener { barcode -> barcode.rawValue?.let(model::openLink) }
            .addOnFailureListener { model.notice("Camera scanner unavailable. Use Open QR code to paste the code.") }
    }

    private fun setAlerts(enabled: Boolean, paymentRequests: Boolean = false) {
        if (enabled && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            if (controller.beginAlertPermission(paymentRequests)) alertPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (paymentRequests) controller.setPaymentRequestAlerts(this, enabled)
        else controller.setAlerts(enabled)
    }
}
