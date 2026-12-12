package com.uncharted.kinrill.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.uncharted.kinrill.domain.KinrillAppLinks

@Composable
fun QrCodeDialog(title: String, code: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val shareLink = remember(code) { KinrillAppLinks.forSharing(code) }
    val bitmap = remember(code) {
        val size = 512
        val matrix = QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 4))
        val pixels = IntArray(size * size) { index ->
            if (matrix[index % size, index / size]) 0xFF005142.toInt() else 0xFFFFFFFF.toInt()
        }
        Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    KinrillModalSheet(
        title = title,
        subtitle = "Solana Devnet",
        onDismiss = onDismiss,
        headerTrailing = { TextButton(onClick = onDismiss) { Text("Close") } },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = Color.White,
                shadowElevation = 2.dp,
            ) {
                Image(
                    bitmap = bitmap,
                    contentDescription = title,
                    modifier = Modifier.padding(16.dp).size(220.dp),
                )
            }
            ExpressivePill(
                text = "Solana Devnet",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Button(
                modifier = Modifier.fillMaxWidth().height(52.dp),
                onClick = {
                    val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareLink)
                    context.startActivity(Intent.createChooser(share, title))
                },
            ) { Text(if (shareLink == code) "Share code" else "Share link") }
        }
    }
}
