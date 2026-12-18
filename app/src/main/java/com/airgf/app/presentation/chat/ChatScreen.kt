package com.airgf.app.presentation.chat

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.airgf.app.ads.BannerAdView
import com.airgf.app.core.navigation.Route
import com.airgf.app.domain.model.Message
import com.airgf.app.llm.LlmEngine
import com.airgf.app.presentation.components.ChatBubble
import com.airgf.app.presentation.components.CompanionStatus
import com.airgf.app.presentation.components.companionStatus
import com.airgf.app.presentation.components.ChatDateDivider
import com.airgf.app.presentation.components.GfAvatar
import com.airgf.app.presentation.components.GlassPanel
import com.airgf.app.presentation.components.GradientBackground
import com.airgf.app.presentation.components.MainBottomNav
import com.airgf.app.presentation.components.PillTextField
import com.airgf.app.presentation.components.SpicyModeBanner
import com.airgf.app.presentation.components.TypingIndicator
import com.airgf.app.presentation.components.shouldShowDateDivider
import com.airgf.app.presentation.theme.OnSurface
import com.airgf.app.presentation.theme.OnSurfaceVariant
import com.airgf.app.presentation.theme.OutlineVariant
import com.airgf.app.presentation.theme.Primary
import com.airgf.app.presentation.theme.PrimaryContainer
import com.airgf.app.presentation.theme.PurpleShadow
import com.airgf.app.presentation.theme.SurfaceContainerHigh
import com.airgf.app.presentation.theme.UserBubbleEnd
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ChatScreen(
    navController: NavController,
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val uiState by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val gfName = uiState.gfProfile?.name ?: "Your GF"
    val isKeyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var isInputFocused by remember { mutableStateOf(false) }
    var previewImagePath by remember { mutableStateOf<String?>(null) }
    var pendingReport by remember { mutableStateOf<Message?>(null) }
    val context = LocalContext.current
    val status = companionStatus(
        llmState = uiState.llmState,
        isInitializing = uiState.isInitializing,
        modelMissing = uiState.modelMissing,
        modelDownloadPercent = uiState.modelDownloadPercent,
    )
    // Survives the activity being recreated while the camera app is in front.
    var pendingCameraUri by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraPath by rememberSaveable { mutableStateOf<String?>(null) }

    val pickMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        uri?.let { viewModel.onImagePicked(it) }
    }

    // TakePicture hands off to the user's camera app, so Amoura needs no
    // CAMERA permission of its own. The photo comes back through our
    // FileProvider and then follows exactly the gallery path.
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = pendingCameraUri?.let(Uri::parse)
        val file = pendingCameraPath?.let(::File)
        pendingCameraUri = null
        pendingCameraPath = null
        if (success && uri != null && (file?.length() ?: 0L) > 0L) {
            viewModel.onCameraCaptured(uri)
        } else {
            file?.delete()
            if (success) {
                scope.launch { snackbarHostState.showSnackbar("The camera didn't save a photo. Try again.") }
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) viewModel.startVoiceInput() else viewModel.onVoicePermissionDenied()
    }

    val onMicClick: () -> Unit = {
        when (uiState.voicePhase) {
            VoiceInputPhase.Listening -> viewModel.finishVoiceInput()
            VoiceInputPhase.Processing -> Unit
            VoiceInputPhase.Idle -> {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    viewModel.startVoiceInput()
                } else {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }

    LaunchedEffect(uiState.error) {
        uiState.error?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearError()
        }
    }

    LaunchedEffect(uiState.messages.size, uiState.streamingText, uiState.isGenerating) {
        val itemCount = uiState.messages.size +
            (if (uiState.isGenerating) 1 else 0)
        if (itemCount > 0) {
            listState.animateScrollToItem(itemCount - 1)
        }
    }

    LaunchedEffect(isKeyboardOpen, isInputFocused) {
        val itemCount = uiState.messages.size +
            (if (uiState.isGenerating) 1 else 0)
        if (itemCount > 0 && (isKeyboardOpen || isInputFocused)) {
            listState.animateScrollToItem(itemCount - 1)
        }
    }

    pendingReport?.let { message ->
        AlertDialog(
            onDismissRequest = { pendingReport = null },
            title = { Text("Report AI response?") },
            text = { Text("Only this response and up to two preceding messages will be included after you confirm.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.reportMessage(message)
                    pendingReport = null
                }) { Text("Report") }
            },
            dismissButton = {
                TextButton(onClick = { pendingReport = null }) { Text("Cancel") }
            },
        )
    }

    GradientBackground(showRadialGlow = true) {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                ChatTopBar(
                    gfName = gfName,
                    visualTemplate = uiState.gfProfile?.visualTemplate,
                    status = status,
                    ttsEnabled = uiState.ttsEnabled,
                    isSpeaking = uiState.isSpeaking,
                    onToggleTts = viewModel::toggleTtsEnabled,
                    onCallClick = { navController.navigate(Route.Call.path) },
                    onCharacterClick = { navController.navigate(Route.Character.path) },
                    onSettingsClick = { navController.navigate(Route.Settings.path) },
                    onRequestImage = viewModel::requestImage,
                )
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.ime.union(WindowInsets.navigationBars),
                        ),
                ) {
                    if (uiState.pendingImageUri != null) {
                        PendingImagePreview(
                            imageUri = uiState.pendingImageUri,
                            bitmap = uiState.pendingImageBitmap,
                            onDismiss = viewModel::clearPendingImage,
                        )
                    }

                    if (uiState.showAttachmentOptions) {
                        AttachmentOptionsSheet(
                            onGalleryClick = {
                                pickMediaLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onCameraClick = {
                                viewModel.dismissAttachmentOptions()
                                val capture = createCameraCapture(context)
                                if (capture == null) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Couldn't prepare a file for the photo.")
                                    }
                                } else {
                                    pendingCameraUri = capture.first.toString()
                                    pendingCameraPath = capture.second.absolutePath
                                    try {
                                        cameraLauncher.launch(capture.first)
                                    } catch (_: ActivityNotFoundException) {
                                        capture.second.delete()
                                        pendingCameraUri = null
                                        pendingCameraPath = null
                                        scope.launch {
                                            snackbarHostState.showSnackbar("No camera app on this device. Gallery still works.")
                                        }
                                    }
                                }
                            },
                            onDismiss = viewModel::dismissAttachmentOptions,
                        )
                    }

                    if (uiState.isSpeaking) {
                        SpeakingBar(gfName = gfName, onStop = viewModel::stopSpeaking)
                    }

                    uiState.voiceNotice?.let { notice ->
                        VoiceNoticePanel(
                            notice = notice,
                            onOpenSettings = {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null),
                                        ),
                                    )
                                }
                            },
                            onDismiss = viewModel::dismissVoiceNotice,
                        )
                    }

                    if (uiState.voicePhase != VoiceInputPhase.Idle) {
                        ListeningPanel(
                            phase = uiState.voicePhase,
                            partial = uiState.voicePartial,
                            levelDb = uiState.voiceLevel,
                            onCancel = viewModel::cancelVoiceInput,
                            onDone = viewModel::finishVoiceInput,
                        )
                    }

                    ChatInputBar(
                        inputText = uiState.inputText,
                        isGenerating = uiState.isGenerating || uiState.llmState !is LlmEngine.LlmState.Ready,
                        // Dictation doesn't need the model, so the mic stays
                        // usable while she's offline; only a reply in flight
                        // blocks it, since that reply is about to be spoken.
                        micEnabled = !uiState.isGenerating,
                        voicePhase = uiState.voicePhase,
                        onInputChange = viewModel::onInputChange,
                        onInputFocusChanged = { isInputFocused = it },
                        onSend = viewModel::sendMessage,
                        onVoiceInputClick = onMicClick,
                        onAttachImage = viewModel::toggleAttachmentOptions,
                        hasPendingImage = uiState.pendingImageUri != null,
                    )
                    if (!isKeyboardOpen) {
                        if (!uiState.isSubscribed) {
                            BannerAdView(canRequestAds = viewModel.canRequestAds)
                        }
                        MainBottomNav(
                            currentRoute = Route.Chat,
                            onNavigate = { route ->
                                if (route != Route.Chat) {
                                    navController.navigate(route.path) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                        )
                    }
                }
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                // Chat history stays visible and scrollable in every model
                // state. A banner above it explains loading, a missing or
                // damaged model, or an engine failure, with working actions.
                Column(modifier = Modifier.fillMaxSize()) {
                    when {
                        uiState.modelDownloadPercent != null -> ModelStatusBanner(
                            message = "Downloading the AI model… ${uiState.modelDownloadPercent}%",
                            showSpinner = true,
                        )
                        uiState.isInitializing || uiState.llmState is LlmEngine.LlmState.Loading ->
                            ModelStatusBanner(message = "Loading the AI model…", showSpinner = true)
                        uiState.modelMissing -> ModelStatusBanner(
                            message = "The AI model isn't on this device yet, or the copy here is damaged. " +
                                "Download it to start chatting — it's a large file, so Wi-Fi is best.",
                            primaryLabel = "Download model",
                            onPrimary = viewModel::redownloadModel,
                        )
                        uiState.llmState is LlmEngine.LlmState.Error -> ModelStatusBanner(
                            message = (uiState.llmState as LlmEngine.LlmState.Error).message,
                            primaryLabel = "Download model again",
                            onPrimary = viewModel::redownloadModel,
                            secondaryLabel = "Try again",
                            onSecondary = viewModel::retryLlmInit,
                        )
                    }
                    if (uiState.spicyModeActive) {
                        SpicyModeBanner()
                    }

                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                itemsIndexed(
                                    items = uiState.messages,
                                    key = { _, message -> message.id },
                                ) { index, message ->
                                    val previous = uiState.messages.getOrNull(index - 1)
                                    if (shouldShowDateDivider(message.timestamp, previous?.timestamp)) {
                                        Box(
                                            modifier = Modifier.fillMaxWidth(),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            ChatDateDivider(timestamp = message.timestamp)
                                        }
                                    }

                                    val showAvatar = !message.isUser &&
                                        (previous == null || previous.isUser || !shouldShowDateDivider(message.timestamp, previous.timestamp))

                                    ChatBubble(
                                        message = message,
                                        gfName = gfName,
                                        visualTemplate = uiState.gfProfile?.visualTemplate,
                                        showAvatar = showAvatar,
                                        modifier = Modifier.padding(vertical = 4.dp),
                                        onImageClick = { previewImagePath = it },
                                        onReport = { pendingReport = it },
                                    )
                                }

                                if (uiState.isGenerating) {
                                    item(key = "streaming") {
                                        StreamingBubble(
                                            gfName = gfName,
                                            visualTemplate = uiState.gfProfile?.visualTemplate,
                                            streamingText = uiState.streamingText,
                                            showTypingIndicator = uiState.streamingText.isEmpty(),
                                            isGeneratingImage = uiState.isGeneratingImage,
                                        )
                                    }
                                }
                            }
                }
            }
        }

        previewImagePath?.let { imagePath ->
            ImagePreviewDialog(
                imagePath = imagePath,
                onDismiss = { previewImagePath = null },
            )
        }
    }
}

@Composable
private fun ImagePreviewDialog(
    imagePath: String,
    onDismiss: () -> Unit,
) {
    val file = File(imagePath)
    if (!file.exists()) {
        onDismiss()
        return
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = file,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f)),
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close image", tint = Color.White)
            }
        }
    }
}

@Composable
private fun ChatTopBar(
    gfName: String,
    visualTemplate: com.airgf.app.domain.model.VisualTemplate?,
    status: CompanionStatus,
    ttsEnabled: Boolean,
    isSpeaking: Boolean,
    onToggleTts: () -> Unit,
    onCallClick: () -> Unit,
    onCharacterClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onRequestImage: () -> Unit,
) {
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        cornerRadius = 20.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GfAvatar(
                gfName = gfName,
                visualTemplate = visualTemplate,
                prefer3dPreview = true,
                statusDotColor = status.dotColor,
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
            ) {
                Text(
                    text = gfName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = OnSurface,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(status.dotColor),
                    )
                    Text(
                        text = status.label,
                        modifier = Modifier.padding(start = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = OnSurfaceVariant,
                    )
                }
            }

            if (com.airgf.app.core.FeatureFlags.IMAGE_GENERATION_ENABLED) {
                IconButton(onClick = onRequestImage) {
                    Icon(Icons.Outlined.Image, contentDescription = "Request image", tint = Primary)
                }
            }

            IconButton(
                onClick = onToggleTts,
                modifier = if (ttsEnabled && isSpeaking) {
                    Modifier.shadow(8.dp, CircleShape, spotColor = PrimaryContainer.copy(alpha = 0.4f))
                } else {
                    Modifier
                },
            ) {
                Icon(
                    imageVector = if (ttsEnabled) Icons.AutoMirrored.Outlined.VolumeUp else Icons.AutoMirrored.Outlined.VolumeOff,
                    contentDescription = if (ttsEnabled) "Disable speech" else "Enable speech",
                    tint = if (ttsEnabled) Primary else OnSurfaceVariant,
                )
            }

            IconButton(onClick = onCallClick) {
                Icon(Icons.Outlined.Call, contentDescription = "Call", tint = Primary)
            }
            IconButton(onClick = onCharacterClick) {
                Icon(Icons.Outlined.Person, contentDescription = "Character", tint = Primary)
            }
            IconButton(onClick = onSettingsClick) {
                Icon(Icons.Outlined.Settings, contentDescription = "Settings", tint = Primary)
            }
        }
    }
}

@Composable
private fun PendingImagePreview(
    imageUri: Uri?,
    bitmap: android.graphics.Bitmap?,
    onDismiss: () -> Unit,
) {
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        cornerRadius = 16.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SurfaceContainerHigh),
            ) {
                if (bitmap != null) {
                    AsyncImage(
                        model = bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (imageUri != null) {
                    AsyncImage(
                        model = imageUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Text(
                text = "Image attached",
                style = MaterialTheme.typography.bodyMedium,
                color = OnSurfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, contentDescription = "Remove image", tint = OnSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AttachmentOptionsSheet(
    onGalleryClick: () -> Unit,
    onCameraClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        cornerRadius = 16.dp,
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onGalleryClick)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Image, contentDescription = null, tint = Primary)
                Text(
                    text = "Gallery",
                    style = MaterialTheme.typography.bodyLarge,
                    color = OnSurface,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onCameraClick)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.PhotoCamera, contentDescription = null, tint = Primary)
                Text(
                    text = "Camera",
                    style = MaterialTheme.typography.bodyLarge,
                    color = OnSurface,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun ChatInputBar(
    inputText: String,
    isGenerating: Boolean,
    micEnabled: Boolean,
    voicePhase: VoiceInputPhase,
    onInputChange: (String) -> Unit,
    onInputFocusChanged: (Boolean) -> Unit,
    onSend: () -> Unit,
    onVoiceInputClick: () -> Unit,
    onAttachImage: () -> Unit,
    hasPendingImage: Boolean,
) {
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        cornerRadius = 28.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = onAttachImage) {
                Icon(
                    Icons.Outlined.Image,
                    contentDescription = "Attach image",
                    tint = if (hasPendingImage) Primary else OnSurfaceVariant,
                )
            }

            PillTextField(
                value = inputText,
                onValueChange = onInputChange,
                placeholder = "Message...",
                modifier = Modifier.weight(1f),
                singleLine = false,
                onFocusChanged = onInputFocusChanged,
            )

            IconButton(
                onClick = onVoiceInputClick,
                enabled = micEnabled && voicePhase != VoiceInputPhase.Processing,
                modifier = if (voicePhase == VoiceInputPhase.Listening) {
                    Modifier
                        .clip(CircleShape)
                        .background(PrimaryContainer)
                } else {
                    Modifier
                },
            ) {
                Icon(
                    imageVector = if (voicePhase == VoiceInputPhase.Listening) {
                        Icons.Outlined.Stop
                    } else {
                        Icons.Outlined.Mic
                    },
                    contentDescription = if (voicePhase == VoiceInputPhase.Listening) {
                        "Finish voice input"
                    } else {
                        "Voice input"
                    },
                    tint = when {
                        voicePhase == VoiceInputPhase.Listening -> OnSurface
                        micEnabled -> OnSurfaceVariant
                        else -> OnSurfaceVariant.copy(alpha = 0.4f)
                    },
                )
            }

            IconButton(
                onClick = onSend,
                enabled = (inputText.isNotBlank() || hasPendingImage) && !isGenerating,
                modifier = Modifier
                    .size(44.dp)
                    .shadow(8.dp, CircleShape, spotColor = PrimaryContainer.copy(alpha = 0.4f))
                    .clip(CircleShape)
                    .background(
                        if ((inputText.isNotBlank() || hasPendingImage) && !isGenerating) {
                            PrimaryContainer
                        } else {
                            PrimaryContainer.copy(alpha = 0.4f)
                        },
                    ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send",
                    tint = OnSurface,
                )
            }
        }
    }
}

@Composable
private fun StreamingBubble(
    gfName: String,
    visualTemplate: com.airgf.app.domain.model.VisualTemplate?,
    streamingText: String,
    showTypingIndicator: Boolean,
    isGeneratingImage: Boolean = false,
) {
    if (showTypingIndicator) {
        Row(
            modifier = Modifier.padding(vertical = 4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            GfAvatar(
                gfName = gfName,
                visualTemplate = visualTemplate,
                modifier = Modifier.padding(end = 8.dp),
                prefer3dPreview = true,
            )
            if (isGeneratingImage) {
                Column {
                    TypingIndicator()
                    ImageGeneratingPlaceholder(
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            } else {
                TypingIndicator()
            }
        }
    } else {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            ChatBubble(
                message = Message(
                    conversationId = 0,
                    content = streamingText,
                    isUser = false,
                    timestamp = System.currentTimeMillis(),
                ),
                gfName = gfName,
                visualTemplate = visualTemplate,
                showAvatar = true,
                displayContent = streamingText,
            )
            if (isGeneratingImage) {
                ImageGeneratingPlaceholder(
                    modifier = Modifier.padding(start = 48.dp, top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ImageGeneratingPlaceholder(
    modifier: Modifier = Modifier,
) {
    val bubbleShape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 4.dp)
    val infiniteTransition = rememberInfiniteTransition(label = "imageShimmer")
    val shimmerOffset by infiniteTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerOffset",
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 0.7f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseAlpha",
    )

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .height(200.dp)
                .clip(bubbleShape)
                .background(SurfaceContainerHigh.copy(alpha = 0.9f))
                .border(
                    width = 1.dp,
                    color = OutlineVariant.copy(alpha = 0.3f),
                    shape = bubbleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            val shimmerBrush = Brush.linearGradient(
                colors = listOf(
                    PrimaryContainer.copy(alpha = 0.0f),
                    PrimaryContainer.copy(alpha = 0.25f),
                    PrimaryContainer.copy(alpha = 0.0f),
                ),
                start = Offset(shimmerOffset * 400f, 0f),
                end = Offset(shimmerOffset * 400f + 400f, 400f),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(shimmerBrush),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    color = Primary.copy(alpha = pulseAlpha),
                    strokeWidth = 2.5.dp,
                )
                Text(
                    text = "Generating image...",
                    style = MaterialTheme.typography.bodySmall,
                    color = OnSurfaceVariant.copy(alpha = 0.8f),
                )
            }
        }
    }
}

@Composable
private fun ModelStatusBanner(
    message: String,
    showSpinner: Boolean = false,
    primaryLabel: String? = null,
    onPrimary: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        cornerRadius = 20.dp,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showSpinner) {
                    CircularProgressIndicator(color = Primary, modifier = Modifier.size(20.dp))
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = OnSurfaceVariant,
                    modifier = Modifier.padding(start = if (showSpinner) 12.dp else 0.dp),
                )
            }
            if (primaryLabel != null || secondaryLabel != null) {
                Row(
                    modifier = Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (primaryLabel != null && onPrimary != null) {
                        TextButton(onClick = onPrimary) { Text(primaryLabel, color = Primary) }
                    }
                    if (secondaryLabel != null && onSecondary != null) {
                        TextButton(onClick = onSecondary) { Text(secondaryLabel, color = OnSurfaceVariant) }
                    }
                }
            }
        }
    }
}

/**
 * The mic, while it's open. The transcript streams into the composer below
 * this panel as the recognizer hears it, so what's on screen is exactly what
 * will be sent — after the user reads it and taps send themselves.
 */
@Composable
private fun ListeningPanel(
    phase: VoiceInputPhase,
    partial: String,
    levelDb: Float,
    onCancel: () -> Unit,
    onDone: () -> Unit,
) {
    // SpeechRecognizer reports roughly -2 dB for silence and 10 dB for loud.
    val level = ((levelDb + 2f) / 12f).coerceIn(0f, 1f)
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        cornerRadius = 20.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(52.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (phase == VoiceInputPhase.Listening) {
                        Box(
                            modifier = Modifier
                                .size((34 + 18 * level).dp)
                                .clip(CircleShape)
                                .background(PrimaryContainer.copy(alpha = 0.25f + 0.35f * level)),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(PrimaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Mic,
                            contentDescription = null,
                            tint = OnSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                ) {
                    Text(
                        text = if (phase == VoiceInputPhase.Listening) "Listening…" else "Finishing up…",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = OnSurface,
                    )
                    Text(
                        text = partial.ifBlank {
                            if (phase == VoiceInputPhase.Listening) {
                                "Speak now. Your words land in the message box to edit — nothing sends on its own."
                            } else {
                                "Turning that into text."
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (partial.isBlank()) OnSurfaceVariant else OnSurface,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (phase == VoiceInputPhase.Processing) {
                    CircularProgressIndicator(color = Primary, modifier = Modifier.size(20.dp))
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onCancel) { Text("Cancel", color = OnSurfaceVariant) }
                TextButton(
                    onClick = onDone,
                    enabled = phase == VoiceInputPhase.Listening,
                ) {
                    Text(
                        "Done",
                        color = if (phase == VoiceInputPhase.Listening) Primary else OnSurfaceVariant.copy(alpha = 0.5f),
                    )
                }
            }
        }
    }
}

/** A voice problem the user has to act on, kept on screen instead of toasted away. */
@Composable
private fun VoiceNoticePanel(
    notice: VoiceNotice,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        cornerRadius = 20.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.MicOff, contentDescription = null, tint = Primary)
                Text(
                    text = notice.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = OnSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text("Dismiss", color = OnSurfaceVariant) }
                if (notice.offerAppSettings) {
                    TextButton(onClick = onOpenSettings) { Text("Open settings", color = Primary) }
                }
            }
        }
    }
}

/** Visible only while a reply is being read aloud, so stopping it is one tap. */
@Composable
private fun SpeakingBar(gfName: String, onStop: () -> Unit) {
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        cornerRadius = 20.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.VolumeUp,
                contentDescription = null,
                tint = Primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "$gfName is speaking…",
                style = MaterialTheme.typography.bodyMedium,
                color = OnSurfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 10.dp),
            )
            TextButton(onClick = onStop) { Text("Stop", color = Primary) }
        }
    }
}

/**
 * A file for the camera app to write into, plus the FileProvider URI that
 * grants it exactly that one file. Matches the camera_captures path already
 * declared in res/xml/file_paths.xml.
 */
private fun createCameraCapture(context: Context): Pair<Uri, File>? = runCatching {
    val dir = File(context.filesDir, "images/camera").apply { mkdirs() }
    val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    uri to file
}.getOrNull()
