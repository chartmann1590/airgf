package com.airgf.app.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.airgf.app.animation.CharacterAnimationController
import com.airgf.app.core.di.AvatarAssetRepositoryEntryPoint
import com.airgf.app.data.model.AvatarModelSource
import com.airgf.app.domain.model.VisualTemplate
import dagger.hilt.android.EntryPointAccessors
import io.github.sceneview.SceneView
import io.github.sceneview.SurfaceType
import io.github.sceneview.math.Position
import dev.romainguy.kotlin.math.Float3
import io.github.sceneview.node.ModelNode
import io.github.sceneview.node.Node
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberMainLightNode
import io.github.sceneview.rememberModelInstance
import io.github.sceneview.rememberModelLoader

@Composable
fun AvatarModelPreview(
    template: VisualTemplate,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    scaleToUnits: Float = 2.6f,
) {
    val context = LocalContext.current
    val engine = rememberEngine()
    val modelLoader = rememberModelLoader(engine)
    val cameraNode = rememberCameraNode(engine) {
        position = Position(0f, 0f, 4.2f)
        lookAt(Position(0f, 0f, 0f))
    }
    val mainLightNode = rememberMainLightNode(engine) {
        intensity = 25_000f
    }
    val assetRepository = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            AvatarAssetRepositoryEntryPoint::class.java,
        ).avatarAssetRepository()
    }
    val availability = remember(template, assetRepository) {
        assetRepository.resolveAvailability(template)
    }
    val sourcePath = when (val source = availability.source) {
        is AvatarModelSource.BundledAsset -> source.assetPath
        is AvatarModelSource.DownloadedFile -> source.absolutePath
        is AvatarModelSource.ProceduralFallback -> null
    }
    val modelInstance = sourcePath?.let { rememberModelInstance(modelLoader, it) }
    val palette = template.fallbackPalette
    val backgroundBrush = remember(template) {
        Brush.verticalGradient(
            listOf(
                Color(palette.backdropStartColor),
                Color(palette.backdropEndColor),
            ),
        )
    }

    var rigNodes by remember(template) { mutableStateOf<Map<String, Node>>(emptyMap()) }
    var rigBaseRotations by remember(template) { mutableStateOf<Map<String, Float3>>(emptyMap()) }
    var rigBasePositions by remember(template) { mutableStateOf<Map<String, Float3>>(emptyMap()) }
    val rigMotionState = remember(template) { RigMotionState() }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(backgroundBrush),
    ) {
        if (modelInstance != null) {
            SceneView(
                modifier = Modifier.fillMaxSize(),
                surfaceType = SurfaceType.TextureSurface,
                isOpaque = false,
                engine = engine,
                modelLoader = modelLoader,
                cameraNode = cameraNode,
                mainLightNode = mainLightNode,
                onFrame = { frameTimeNanos ->
                    // Idle breathing/blink in the picker too. autoAnimate
                    // can't do this: five of the six rigs have no baked
                    // clips, so the preview runs the same procedural rig
                    // the character screen uses, minus the stage movement.
                    animateProceduralRig(
                        nodes = rigNodes,
                        baseRotations = rigBaseRotations,
                        basePositions = rigBasePositions,
                        action = CharacterAnimationController.AvatarAction.IDLE,
                        jawOpen = 0f,
                        frameTimeNanos = frameTimeNanos,
                        motionState = rigMotionState,
                        supportsBlink = template.featureSet.supportsBlink,
                    )
                },
            ) {
                ModelNode(
                    modelInstance = modelInstance,
                    scaleToUnits = scaleToUnits,
                    centerOrigin = Position(0f, 0f, 0f),
                    autoAnimate = false,
                    apply = {
                        if (rigNodes.isEmpty()) {
                            rigNodes = nodes.mapNotNull { node ->
                                node.name?.let { name -> name to node }
                            }.toMap()
                            rigBaseRotations = rigNodes.mapValues { (_, node) -> node.rotation }
                            rigBasePositions = rigNodes.mapValues { (_, node) -> node.position }
                        }
                    },
                )
            }
        } else {
            ProceduralAvatarPreview(
                template = template,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
