package dev.drivebridge.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.drivebridge.app.BuildConfig
import dev.drivebridge.app.R
import dev.drivebridge.app.care.LiveCarState
import dev.drivebridge.app.ui.theme.DriveBridgeColors
import dev.drivebridge.app.video.DashboardCanvasView

@Composable
fun HelpScreen(
    onRunSetupAgain: () -> Unit,
    onShareLogs: () -> Unit,
) {
    val faqs = listOf(
        R.string.faq_q1 to R.string.faq_a1,
        R.string.faq_q2 to R.string.faq_a2,
        R.string.faq_q3 to R.string.faq_a3,
        R.string.faq_q4 to R.string.faq_a4,
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.help_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )

        faqs.forEach { (qRes, aRes) ->
            Card(
                colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(qRes),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = DriveBridgeColors.AccentTeal,
                    )
                    Text(
                        text = stringResource(aRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DriveBridgeColors.TextSecondary,
                    )
                }
            }
        }

        Button(
            onClick = onRunSetupAgain,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(stringResource(R.string.action_run_setup), fontWeight = FontWeight.Bold)
        }

        OutlinedButton(
            onClick = onShareLogs,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(stringResource(R.string.action_send_logs))
        }
    }
}

@Composable
fun AboutScreen(
    identityPath: String,
    onOpenDevTools: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(R.string.about_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Card(
            colors = CardDefaults.cardColors(containerColor = DriveBridgeColors.SurfaceCard),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "DriveBridge v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = DriveBridgeColors.AccentTeal,
                )
                Text(
                    text = stringResource(R.string.about_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = DriveBridgeColors.TextSecondary,
                )
                Text(
                    text = "Certificate Directory:\n$identityPath",
                    style = MaterialTheme.typography.bodySmall,
                    color = DriveBridgeColors.AccentSky,
                )
            }
        }
        OutlinedButton(
            onClick = onOpenDevTools,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(stringResource(R.string.action_dev_tools))
        }
    }
}

@Composable
fun DashboardScreen(
    liveCarState: LiveCarState,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AndroidView(
            factory = { ctx ->
                DashboardCanvasView(ctx) { liveCarState }
            },
            update = { view -> view.invalidate() },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )
        Spacer(modifier = Modifier.height(4.dp))
    }
}
