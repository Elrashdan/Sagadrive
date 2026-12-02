package dev.drivebridge.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.drivebridge.app.BuildConfig
import dev.drivebridge.app.DriveBridgeApp
import dev.drivebridge.app.R
import dev.drivebridge.app.care.LiveCarState
import dev.drivebridge.app.connection.DisplayMode
import dev.drivebridge.app.settings.AppLanguage
import dev.drivebridge.app.settings.AppSettings
import dev.drivebridge.app.ui.theme.DriveBridgeColors
import dev.drivebridge.app.video.InfotainmentDashboardView
import dev.drivebridge.app.video.keyboard.DashboardKeyboardController
import dev.drivebridge.app.video.keyboard.KeyboardLanguage
import dev.drivebridge.app.video.keyboard.ProvideDashboardKeyboard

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
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(stringResource(R.string.action_run_setup), fontWeight = FontWeight.Bold)
        }

        OutlinedButton(
            onClick = onShareLogs,
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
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
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(stringResource(R.string.action_dev_tools))
        }
    }
}

@Composable
fun DashboardScreen(
    app: DriveBridgeApp,
    settings: AppSettings,
    liveCarState: LiveCarState,
    onSwitchDisplayMode: (DisplayMode) -> Unit,
) {
    DisposableEffect(app) {
        app.telemetryRepository.acquire()
        app.mediaController.start()
        onDispose {
            app.telemetryRepository.release()
        }
    }

    val keyboardController = remember {
        DashboardKeyboardController(
            defaultLanguage = if (settings.language == AppLanguage.EN) KeyboardLanguage.EN else KeyboardLanguage.AR,
        )
    }

    LaunchedEffect(settings.language, settings.keyboardArabicIndicDigits) {
        keyboardController.updatePreferences(
            defaultLanguage = if (settings.language == AppLanguage.EN) KeyboardLanguage.EN else KeyboardLanguage.AR,
            arabicIndicDigits = settings.keyboardArabicIndicDigits,
        )
    }

    LaunchedEffect(settings.pinnedAppPackages) {
        app.installedAppsRepository.refreshInstalledApps(settings.pinnedAppPackages)
    }

    ProvideDashboardKeyboard(controller = keyboardController) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AndroidView(
                factory = { phone -> dev.drivebridge.app.video.CarPreviewFrame(phone) { ctx ->
                    InfotainmentDashboardView(
                        context = ctx,
                        carSize = 1024 to 592,
                        telemetryRepository = app.telemetryRepository,
                        mediaController = app.mediaController,
                        appsRepository = app.installedAppsRepository,
                        liveCarStateProvider = { liveCarState },
                        settingsProvider = { settings },
                        onSwitchDisplayMode = onSwitchDisplayMode,
                        onLaunchApp = { pkg, allowFallback ->
                            app.installedAppsRepository.launchApp(
                                packageName = pkg,
                                virtualDisplayId = null,
                                virtualDisplayIsPublic = false,
                                currentSpeedKmh = app.telemetryRepository.state.value.speedKmh,
                                settings = settings,
                                allowPhoneFallback = allowFallback || true,
                            )
                        },
                        keyboardController = keyboardController,
                    )
                } },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}
