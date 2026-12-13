package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.NoPhotography
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.model.PairingPayload
import com.example.protocol.PairingQrParser
import com.example.ui.components.QrCodeCameraScanner
import com.example.ui.components.StudioCard
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.DeepPurpleBorder
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SyncCyan
import kotlinx.coroutines.delay

@Composable
fun QrScannerScreen(
    onQrPaired: (String) -> Boolean,
    onPairingComplete: () -> Unit,
    onManualEntryClick: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }
    var cameraUnavailable by remember { mutableStateOf(false) }
    var torchAvailable by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var canFlipCamera by remember { mutableStateOf(false) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var matchedPayload by remember { mutableStateOf<PairingPayload?>(null) }
    var scanErrorText by remember { mutableStateOf<String?>(null) }

    val invalidCodeMessage = stringResource(R.string.qr_scanner_invalid_code)

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionRequestedOnce = true
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !permissionRequestedOnce) {
            permissionRequestedOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Auto-clear invalid QR banner so the user can smoothly scan again
    LaunchedEffect(scanErrorText) {
        if (scanErrorText != null) {
            delay(2200L)
            scanErrorText = null
        }
    }

    // Brief visual confirmation before advancing to the paired Dashboard
    LaunchedEffect(matchedPayload) {
        if (matchedPayload != null) {
            delay(650L)
            onPairingComplete()
        }
    }

    fun handleQrDetection(raw: String) {
        if (matchedPayload != null) return
        val parsed = PairingQrParser.parse(raw)
        if (parsed != null) {
            if (onQrPaired(raw)) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                scanErrorText = null
                matchedPayload = parsed
            }
        } else if (scanErrorText == null) {
            scanErrorText = invalidCodeMessage
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        val isWide = maxWidth >= 600.dp

        when {
            !hasCameraPermission -> {
                CameraPermissionGate(
                    permissionDeniedOnce = permissionRequestedOnce,
                    onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    onOpenSettings = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                            )
                        }
                    },
                    onManualEntryClick = onManualEntryClick,
                    onBack = onBack
                )
            }

            cameraUnavailable -> {
                CameraUnavailableFallback(
                    onManualEntryClick = onManualEntryClick,
                    onBack = onBack
                )
            }

            isWide -> {
                Row(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .weight(1.3f)
                            .fillMaxHeight()
                    ) {
                        QrCodeCameraScanner(
                            onQrDetected = ::handleQrDetection,
                            isScanningEnabled = matchedPayload == null,
                            torchEnabled = torchEnabled,
                            useFrontCamera = useFrontCamera,
                            showDefaultReticle = false,
                            onTorchAvailabilityChanged = { avail ->
                                torchAvailable = avail
                                if (!avail) torchEnabled = false
                            },
                            onCanFlipCameraChanged = { canFlipCamera = it },
                            onCameraUnavailable = { cameraUnavailable = true },
                            modifier = Modifier.fillMaxSize()
                        )
                        ScannerViewfinderOverlay(
                            isLocked = matchedPayload != null,
                            hasError = scanErrorText != null,
                            modifier = Modifier.fillMaxSize()
                        )
                        ScannerTopHudBar(
                            torchAvailable = torchAvailable,
                            torchEnabled = torchEnabled,
                            canFlipCamera = canFlipCamera,
                            onToggleTorch = { torchEnabled = !torchEnabled },
                            onFlipCamera = { useFrontCamera = !useFrontCamera },
                            onBack = onBack,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(0.9f)
                            .fillMaxHeight()
                            .background(ObsidianCard)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        ScannerGuidanceContent(
                            matchedPayload = matchedPayload,
                            scanErrorText = scanErrorText,
                            onManualEntryClick = onManualEntryClick
                        )
                    }
                }
            }

            else -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    QrCodeCameraScanner(
                        onQrDetected = ::handleQrDetection,
                        isScanningEnabled = matchedPayload == null,
                        torchEnabled = torchEnabled,
                        useFrontCamera = useFrontCamera,
                        showDefaultReticle = false,
                        onTorchAvailabilityChanged = { avail ->
                            torchAvailable = avail
                            if (!avail) torchEnabled = false
                        },
                        onCanFlipCameraChanged = { canFlipCamera = it },
                        onCameraUnavailable = { cameraUnavailable = true },
                        modifier = Modifier.fillMaxSize()
                    )

                    ScannerViewfinderOverlay(
                        isLocked = matchedPayload != null,
                        hasError = scanErrorText != null,
                        modifier = Modifier.fillMaxSize()
                    )

                    ScannerTopHudBar(
                        torchAvailable = torchAvailable,
                        torchEnabled = torchEnabled,
                        canFlipCamera = canFlipCamera,
                        onToggleTorch = { torchEnabled = !torchEnabled },
                        onFlipCamera = { useFrontCamera = !useFrontCamera },
                        onBack = onBack,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    )

                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(16.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = ObsidianCard.copy(alpha = 0.94f),
                        border = BorderStroke(
                            1.dp,
                            when {
                                matchedPayload != null -> SignalEmerald.copy(alpha = 0.7f)
                                scanErrorText != null -> AlertCrimson.copy(alpha = 0.7f)
                                else -> DeepPurpleBorder
                            }
                        )
                    ) {
                        Box(modifier = Modifier.padding(18.dp)) {
                            ScannerGuidanceContent(
                                matchedPayload = matchedPayload,
                                scanErrorText = scanErrorText,
                                onManualEntryClick = onManualEntryClick
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScannerTopHudBar(
    torchAvailable: Boolean,
    torchEnabled: Boolean,
    canFlipCamera: Boolean,
    onToggleTorch: () -> Unit,
    onFlipCamera: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Surface(
            shape = CircleShape,
            color = ObsidianBlack.copy(alpha = 0.72f),
            border = BorderStroke(1.dp, DeepPurpleBorder)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("qr_scanner_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.qr_scanner_back_desc),
                    tint = Color.White
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(999.dp),
            color = ObsidianBlack.copy(alpha = 0.72f),
            border = BorderStroke(1.dp, DeepPurpleBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.QrCodeScanner,
                    contentDescription = null,
                    tint = NeonPurple,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.qr_scanner_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (torchAvailable) {
                Surface(
                    shape = CircleShape,
                    color = if (torchEnabled) NeonPurple.copy(alpha = 0.9f) else ObsidianBlack.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, if (torchEnabled) ElectricViolet else DeepPurpleBorder)
                ) {
                    IconButton(
                        onClick = onToggleTorch,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("qr_scanner_torch_button")
                    ) {
                        Icon(
                            imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            contentDescription = stringResource(
                                if (torchEnabled) R.string.qr_scanner_torch_on_desc else R.string.qr_scanner_torch_off_desc
                            ),
                            tint = if (torchEnabled) Color(0xFF140524) else Color.White
                        )
                    }
                }
            }
            if (canFlipCamera) {
                Surface(
                    shape = CircleShape,
                    color = ObsidianBlack.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, DeepPurpleBorder)
                ) {
                    IconButton(
                        onClick = onFlipCamera,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("qr_scanner_flip_camera_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cameraswitch,
                            contentDescription = stringResource(R.string.qr_scanner_flip_camera_desc),
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScannerViewfinderOverlay(
    isLocked: Boolean,
    hasError: Boolean,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "qr_laser_sweep")
    val laserProgress by infiniteTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laser_y"
    )

    val accentColor = when {
        isLocked -> SignalEmerald
        hasError -> AlertCrimson
        else -> NeonPurple
    }

    Canvas(modifier = modifier) {
        val boxSide = (minOf(size.width, size.height) * 0.66f).coerceIn(220.dp.toPx(), 300.dp.toPx())
        val left = (size.width - boxSide) / 2f
        val top = (size.height - boxSide) * 0.40f
        val cornerPx = 24.dp.toPx()

        val cutoutPath = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(left, top, left + boxSide, top + boxSide),
                    cornerRadius = CornerRadius(cornerPx, cornerPx)
                )
            )
        }

        // Translucent obsidian scrim outside the viewfinder cutout
        clipPath(cutoutPath, clipOp = ClipOp.Difference) {
            drawRect(color = ObsidianBlack.copy(alpha = 0.68f))
        }

        // Subtle inner border
        drawRoundRect(
            color = accentColor.copy(alpha = 0.35f),
            topLeft = Offset(left, top),
            size = Size(boxSide, boxSide),
            cornerRadius = CornerRadius(cornerPx, cornerPx),
            style = Stroke(width = 1.5.dp.toPx())
        )

        // Glowing corner brackets
        val bracketLen = 30.dp.toPx()
        val strokeWidth = 4.dp.toPx()
        val right = left + boxSide
        val bottom = top + boxSide

        // Top-left
        drawLine(accentColor, Offset(left, top + cornerPx), Offset(left, top + cornerPx + bracketLen), strokeWidth, StrokeCap.Round)
        drawLine(accentColor, Offset(left + cornerPx, top), Offset(left + cornerPx + bracketLen, top), strokeWidth, StrokeCap.Round)
        // Top-right
        drawLine(accentColor, Offset(right, top + cornerPx), Offset(right, top + cornerPx + bracketLen), strokeWidth, StrokeCap.Round)
        drawLine(accentColor, Offset(right - cornerPx, top), Offset(right - cornerPx - bracketLen, top), strokeWidth, StrokeCap.Round)
        // Bottom-left
        drawLine(accentColor, Offset(left, bottom - cornerPx), Offset(left, bottom - cornerPx - bracketLen), strokeWidth, StrokeCap.Round)
        drawLine(accentColor, Offset(left + cornerPx, bottom), Offset(left + cornerPx + bracketLen, bottom), strokeWidth, StrokeCap.Round)
        // Bottom-right
        drawLine(accentColor, Offset(right, bottom - cornerPx), Offset(right, bottom - cornerPx - bracketLen), strokeWidth, StrokeCap.Round)
        drawLine(accentColor, Offset(right - cornerPx, bottom), Offset(right - cornerPx - bracketLen, bottom), strokeWidth, StrokeCap.Round)

        // Animated laser sweep when actively scanning
        if (!isLocked) {
            val y = top + boxSide * laserProgress
            val inset = 14.dp.toPx()
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        SyncCyan,
                        NeonPurple,
                        SyncCyan,
                        Color.Transparent
                    ),
                    startX = left + inset,
                    endX = right - inset
                ),
                start = Offset(left + inset, y),
                end = Offset(right - inset, y),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun ScannerGuidanceContent(
    matchedPayload: PairingPayload?,
    scanErrorText: String?,
    onManualEntryClick: () -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (matchedPayload != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = SignalEmerald,
                    modifier = Modifier.size(32.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.qr_scanner_pairing_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = SignalEmerald
                    )
                    Text(
                        text = "${matchedPayload.deviceName} • ${matchedPayload.host}:${matchedPayload.controlPort}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.5.dp,
                    color = SignalEmerald
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = NeonPurple.copy(alpha = 0.16f),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Computer,
                            contentDescription = null,
                            tint = SyncCyan,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.qr_scanner_subtitle),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.qr_scanner_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(
                visible = scanErrorText != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AlertCrimson.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, AlertCrimson.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = AlertCrimson,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = scanErrorText.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = AlertCrimson
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onManualEntryClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("qr_manual_entry_button"),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, DeepPurpleBorder)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Keyboard,
                    contentDescription = null,
                    tint = ElectricViolet,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text = stringResource(R.string.qr_scanner_manual_fallback),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun CameraPermissionGate(
    permissionDeniedOnce: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onManualEntryClick: () -> Unit,
    onBack: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .padding(20.dp)
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(48.dp)
                .testTag("qr_scanner_back_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.qr_scanner_back_desc),
                tint = Color.White
            )
        }

        StudioCard(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 460.dp),
            highlightBorder = true
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = NeonPurple.copy(alpha = 0.16f),
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.QrCodeScanner,
                            contentDescription = null,
                            tint = NeonPurple,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.qr_scanner_camera_needed_title),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(R.string.permission_camera_rationale),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("qr_request_camera_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonPurple,
                        contentColor = Color(0xFF140524)
                    )
                ) {
                    Text(
                        text = stringResource(R.string.qr_scanner_grant_camera),
                        fontWeight = FontWeight.Bold
                    )
                }

                if (permissionDeniedOnce) {
                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("qr_open_settings_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, DeepPurpleBorder)
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, tint = SyncCyan)
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.qr_scanner_open_settings))
                    }
                }

                OutlinedButton(
                    onClick = onManualEntryClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("qr_manual_entry_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DeepPurpleBorder)
                ) {
                    Text(stringResource(R.string.qr_scanner_manual_fallback))
                }
            }
        }
    }
}

@Composable
private fun CameraUnavailableFallback(
    onManualEntryClick: () -> Unit,
    onBack: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .padding(20.dp)
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(48.dp)
                .testTag("qr_scanner_back_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.qr_scanner_back_desc),
                tint = Color.White
            )
        }

        StudioCard(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 460.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianElevated,
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.NoPhotography,
                            contentDescription = null,
                            tint = ElectricViolet,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.qr_scanner_no_camera_title),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(R.string.qr_scanner_no_camera_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onManualEntryClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("qr_manual_entry_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonPurple,
                        contentColor = Color(0xFF140524)
                    )
                ) {
                    Text(
                        text = stringResource(R.string.qr_scanner_manual_fallback),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
