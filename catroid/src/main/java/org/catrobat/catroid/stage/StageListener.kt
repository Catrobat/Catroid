/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2026 The Catrobat Team
 * (<http://developer.catrobat.org/credits>)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * An additional term exception under section 7 of the GNU Affero
 * General Public License, version 3, is available at
 * http://developer.catrobat.org/license_additional_term
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.catrobat.catroid.stage

import android.content.res.Resources
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.badlogic.gdx.ApplicationListener
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.BitmapFont
import com.badlogic.gdx.graphics.g2d.GlyphLayout
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Group
import com.badlogic.gdx.scenes.scene2d.InputEvent
import com.badlogic.gdx.scenes.scene2d.InputListener
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.utils.Array
import com.badlogic.gdx.utils.Scaling
import com.badlogic.gdx.utils.ScreenUtils
import com.badlogic.gdx.utils.viewport.ExtendViewport
import com.badlogic.gdx.utils.viewport.ScalingViewport
import com.badlogic.gdx.utils.viewport.Viewport
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.camera.CameraManager
import org.catrobat.catroid.camera.CameraStage
import org.catrobat.catroid.common.Constants.SCREENSHOT_AUTOMATIC_FILE_NAME
import org.catrobat.catroid.common.Constants.SCREENSHOT_MANUAL_FILE_NAME
import org.catrobat.catroid.common.ScreenModes
import org.catrobat.catroid.common.ScreenValues
import org.catrobat.catroid.common.ThreadScheduler
import org.catrobat.catroid.content.EventWrapper
import org.catrobat.catroid.content.Look
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.SoundBackup
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.WhenStageExitedScript
import org.catrobat.catroid.content.eventids.AnyGamepadButtonPressedEventId
import org.catrobat.catroid.content.eventids.EventId
import org.catrobat.catroid.content.eventids.GamepadButtonPressedEventId
import org.catrobat.catroid.content.eventids.GamepadEventId
import org.catrobat.catroid.embroidery.DSTPatternManager
import org.catrobat.catroid.embroidery.EmbroideryPatternManager
import org.catrobat.catroid.formulaeditor.SensorHandler
import org.catrobat.catroid.formulaeditor.UserDataWrapper
import org.catrobat.catroid.gamepad.GamepadInput
import org.catrobat.catroid.io.SoundManager
import org.catrobat.catroid.physics.PhysicsDebugSettings
import org.catrobat.catroid.physics.PhysicsLook
import org.catrobat.catroid.physics.PhysicsWorld
import org.catrobat.catroid.physics.shapebuilder.PhysicsShapeBuilder
import org.catrobat.catroid.pocketmusic.mididriver.MidiSoundManager
import org.catrobat.catroid.stage.gamepad.GamepadUsage
import org.catrobat.catroid.ui.dialogs.StageDialog
import org.catrobat.catroid.ui.recyclerview.controller.SpriteController
import org.catrobat.catroid.utils.Resolution
import org.catrobat.catroid.utils.TouchUtil
import org.catrobat.catroid.web.WebConnectionHolder
import org.koin.java.KoinJavaComponent.get
import java.io.File
import java.util.function.BooleanSupplier
import kotlin.math.pow
import kotlin.math.sqrt

open class StageListener : ApplicationListener {
    private var deltaActionTimeDivisor = INITIAL_ACTION_TIME_DIVISOR

    private var _stage: Stage? = null
    open val stage: Stage? get() = _stage
    private val activeStage get() = checkNotNull(_stage)

    @Volatile
    private var paused = true
    private var finished = false
    private var reloadProject = false

    @JvmField
    var firstFrameDrawn = false

    private var makeScreenshot = false

    @Volatile
    private var _cameraStage: CameraStage? = null
    open val cameraStage: CameraStage? get() = _cameraStage
    private var screenshotWidth = 0
    private var screenshotHeight = 0
    private var screenshotX = 0
    private var screenshotY = 0

    // Read the same project manager on each access, including during stage replacement.
    @Suppress("DEPRECATION")
    private val projectManager get() = ProjectManager.getInstance()

    private var project: Project? = null
    private lateinit var scene: Scene

    // A fresh start can reuse the Scene object. Only continuing a backup resumes the same scripts.
    @Volatile
    private var _sceneRun = CameraManager.SceneState()
    open val sceneRun: CameraManager.SceneState get() = _sceneRun
    private var pendingSceneChange: Runnable? = null

    private var physicsWorld: PhysicsWorld? = null
    private var camera: OrthographicCamera? = null
    private var batch: Batch? = null
    private var font: BitmapFont? = null
    private var passepartout: Passepartout? = null
    private var viewPort: Viewport? = null
    lateinit var shapeRenderer: ShapeRenderer
    private var _penActor: PenActor? = null
    open val penActor: PenActor? get() = _penActor
    private var _plotActor: PlotActor? = null
    open val plotActor: PlotActor? get() = _plotActor

    @JvmField
    var embroideryPatternManager: EmbroideryPatternManager? = null

    @JvmField
    var webConnectionHolder = WebConnectionHolder()

    private var sprites: MutableList<Sprite>? = null
    open val spritesFromStage: MutableList<Sprite>? get() = sprites
    private val activeSprites get() = checkNotNull(sprites)
    lateinit var cameraPositioner: CameraPositioner

    private var makeTestPixels = false
    private lateinit var testPixels: ByteArray
    private var testX = 0
    private var testY = 0
    private var testWidth = 0
    private var testHeight = 0

    private var stageDialog: StageDialog? = null
    private val display = StageDisplay()

    @JvmField
    var axesOn = false

    private val stageBackupMap = HashMap<String, StageBackup>()
    private var inputListener: InputListener? = null
    private val bubbleActorMap = HashMap<Sprite, ShowBubbleActor>()
    private var screenshotName: String? = null
    private var screenshotSaverCallback: ScreenshotSaverCallback? = null
    private lateinit var screenshotSaver: ScreenshotSaver

    open val gamepadInput = GamepadInput()

    @Volatile
    private var cachedGamepadUsage: GamepadUsage? = null

    /** The gamepad elements of the running project, which do not change while the stage runs. */
    open val gamepadUsage: GamepadUsage
        get() = cachedGamepadUsage ?: GamepadUsage.of(project).also { cachedGamepadUsage = it }

    open val stageExitController = StageExitController({ project }, ::gamepadUsage)

    open fun setMaxViewPort(maxViewPort: Resolution) {
        display.maxViewPort = maxViewPort
    }

    override fun create() {
        deltaActionTimeDivisor = INITIAL_ACTION_TIME_DIVISOR
        shapeRenderer = ShapeRenderer()
        val currentProject = projectManager.currentProject
        project = currentProject
        cachedGamepadUsage = null
        scene = projectManager.currentlyPlayingScene

        val currentStage = _stage
        if (currentStage == null) {
            display.createNewStage(currentProject)
            Gdx.input.inputProcessor = _stage
            // A scene change also calls create(), but a held button stays held across it.
            gamepadInput.reset()
        } else {
            currentStage.root.clear()
        }
        display.initScreenMode(currentProject)
        initStageInputListener()
        screenshotSaver = ScreenshotSaver(Gdx.files, screenshotPath, screenshotWidth, screenshotHeight)
        font = getLabelFont(currentProject)
        physicsWorld = scene.resetPhysicsWorld()
        val sceneSprites = ArrayList(scene.spriteList)
        sprites = sceneSprites
        for (sprite in sceneSprites) {
            sprite.resetConditionScriptTriggers()
        }

        embroideryPatternManager = DSTPatternManager()
        initActors(sceneSprites)
        display.createOverlays()
    }

    open fun setPaused(paused: Boolean) {
        this.paused = paused
    }

    private fun getLabelFont(project: Project) = BitmapFont().apply {
        color = AXIS_COLOR
        data.setScale(getFontScaleFactor(project, this, GlyphLayout()))
    }

    @VisibleForTesting
    open fun getFontScaleFactor(project: Project, font: BitmapFont, tempAxisLabelLayout: GlyphLayout): Float {
        val header = project.xmlHeader
        tempAxisLabelLayout.setText(font, (header.virtualScreenWidth / 2).toString())
        val shortDisplaySide = if (header.islandscapeMode()) header.virtualScreenHeight else header.virtualScreenWidth
        return AXIS_FONT_SIZE_SCALE_FACTOR * shortDisplaySide / tempAxisLabelLayout.height
    }

    private fun initActors(sprites: List<Sprite>) {
        if (sprites.isEmpty()) return
        for (sprite in sprites) {
            sprite.resetSprite()
            sprite.look.createBrightnessContrastHueShader()
            activeStage.addActor(sprite.look)
        }
        // Fresh scenes create new schedulers instead of passing through resume().
        if (_sceneRun.isRestoring) {
            setSchedulerStateForAllLooks(ThreadScheduler.RUNNING)
        }

        _penActor = PenActor()
        activeStage.addActor(_penActor)
        _penActor?.setZIndex(Z_LAYER_PEN_ACTOR)

        _plotActor = PlotActor()
        activeStage.addActor(_plotActor)
        _plotActor?.setZIndex(Z_LAYER_PEN_ACTOR)

        val embroideryActor = EmbroideryActor(calculateScreenRatio(), checkNotNull(embroideryPatternManager), shapeRenderer)
        activeStage.addActor(embroideryActor)
        embroideryActor.setZIndex(Z_LAYER_EMBROIDERY_ACTOR)
    }

    open fun cloneSpriteAndAddToStage(cloneMe: Sprite) {
        val copy = SpriteController().copyForCloneBrick(cloneMe)
        copy.myOriginal = if (cloneMe.isClone) cloneMe.myOriginal else cloneMe
        copy.look.createBrightnessContrastHueShader()
        addCloneActorToStage(activeStage, activeStage.root, cloneMe.look, copy.look)
        activeSprites.add(copy)
        if (copy.lookList.isNotEmpty()) {
            val currentLookDataIndex = cloneMe.lookList.indexOf(cloneMe.look.lookData)
            copy.look.lookData = copy.lookList[currentLookDataIndex]
        }
        copy.initializeEventThreads(EventId.START_AS_CLONE)
        copy.initConditionScriptTriggers()
    }

    open fun addCloneActorToStage(stage: Stage, rootGroup: Group, cloneMeLook: Look, copyLook: Look) {
        if (!stage.actors.contains(cloneMeLook, true)) {
            rootGroup.addActor(cloneMeLook)
        }
        rootGroup.addActorBefore(cloneMeLook, copyLook)
    }

    open fun removeClonedSpriteFromStage(sprite: Sprite): Boolean {
        if (!sprite.isClone) return false
        val removedSprite = activeSprites.remove(sprite)
        if (removedSprite) {
            sprite.look.remove()
            sprite.invalidate()
        }
        return removedSprite
    }

    private fun removeAllClonedSpritesFromStage() {
        for (sprite in ArrayList(activeSprites)) {
            if (sprite.isClone) removeClonedSpriteFromStage(sprite)
        }
        StageActivity.resetNumberOfClonedSprites()
    }

    open fun getAllClonesOfSprite(sprite: Sprite): List<Sprite> = activeSprites.filter { candidate ->
        candidate.isClone && candidate.name.split(CLONE_NAME_SUFFIX).first() == sprite.name
    }

    private fun disposeClonedSprites() {
        for (projectScene in projectManager.currentProject.sceneList) {
            projectScene.removeClonedSprites()
        }
    }

    private fun initStageInputListener() {
        if (inputListener == null) inputListener = StageInputListener()
        activeStage.addListener(inputListener)
    }

    private class StageInputListener : InputListener() {
        override fun touchDown(event: InputEvent, x: Float, y: Float, pointer: Int, button: Int): Boolean {
            TouchUtil.touchDown(event.stageX, event.stageY, pointer)
            return true
        }

        override fun touchUp(event: InputEvent, x: Float, y: Float, pointer: Int, button: Int) {
            TouchUtil.touchUp(pointer)
        }

        override fun touchDragged(event: InputEvent, x: Float, y: Float, pointer: Int) {
            TouchUtil.updatePosition(event.stageX, event.stageY, pointer)
        }
    }

    open fun menuResume() {
        if (!reloadProject) paused = false
    }

    open fun menuPause() {
        if (finished || reloadProject) return
        paused = true
        webConnectionHolder.onPause()
    }

    open fun transitionToScene(sceneName: String?) {
        continueScene(sceneName, restoreCamera = true)
    }

    private fun continueScene(sceneName: String?, restoreCamera: Boolean) {
        val newScene = projectManager.currentProject.getSceneByName(sceneName) ?: return
        if (!leaveScene { continueScene(sceneName, restoreCamera) }) return

        scene = newScene
        projectManager.currentlyPlayingScene = scene
        val backup = stageBackupMap[scene.name]
        if (backup != null) {
            restoreFromBackup(backup)
            if (restoreCamera) restoreSceneCamera(backup.sceneRun)
        } else if (restoreCamera) {
            startSceneCamera()
        }

        if (scene.firstStart) create() else resume()
        Gdx.input.inputProcessor = _stage
    }

    open fun startScene(sceneName: String?) {
        val newScene = projectManager.currentProject.getSceneByName(sceneName) ?: return
        if (!leaveScene { startScene(sceneName) }) return

        scene = newScene
        projectManager.currentlyPlayingScene = scene
        startSceneCamera()
        SoundManager.getInstance().clear()
        get(SpeechRecognitionHolderFactory::class.java).instance.destroy()
        stageBackupMap.remove(sceneName)
        Gdx.input.inputProcessor = _stage

        // Fresh starts must drop any persisted stitch/plot state before the scene is recreated.
        for (sprite in scene.spriteList) {
            sprite.resetDrawingState()
        }
        scene.firstStart = true
        create()
    }

    /** Stop exit scripts in the background, objects and clones so they cannot resume with the scene. */
    private fun stopCatchScripts() {
        for (sprite in activeSprites) {
            for (script in sprite.scriptList) {
                if (script is WhenStageExitedScript) {
                    sprite.look.removeThreadsWithScript(script)
                }
            }
        }
    }

    open fun reloadProject(stageDialog: StageDialog?) {
        if (reloadProject) return
        this.stageDialog = stageDialog
        if (projectManager.startScene.name != scene.name) {
            // Restart initializes a fresh camera run below. Never bind the discarded scene's camera.
            continueScene(projectManager.startScene.name, restoreCamera = false)
        }
        stageBackupMap.clear()
        retireSceneRun()
        checkNotNull(embroideryPatternManager).clear()
        StageActivity.getActiveCameraManager()?.let {
            it.reset()
            it.startScene(_sceneRun, scene)
        }
        StageActivity.getActiveVibrationManager()?.reset()
        TouchUtil.reset()
        MidiSoundManager.getInstance().reset()
        removeAllClonedSpritesFromStage()

        UserDataWrapper.resetAllUserData(projectManager.currentProject)
        for (projectScene in projectManager.currentProject.sceneList) {
            for (sprite in projectScene.spriteList) {
                sprite.resetDrawingState()
            }
            projectScene.firstStart = true
        }
        reloadProject = true
    }

    override fun resume() {
        // The menu gates frames. A restored scene still needs its schedulers ready when it closes.
        setSchedulerStateForAllLooks(ThreadScheduler.RUNNING)
        if (!paused) SoundManager.getInstance().resume()
        for (sprite in activeSprites) {
            sprite.look.refreshTextures(true)
        }
    }

    override fun pause() {
        if (finished || _stage == null) return
        // A menu pause can arrive partway through the outgoing scene's last tick.
        setSchedulerStateForAllLooks(ThreadScheduler.SUSPENDED)
        if (!paused) SoundManager.getInstance().pause()
    }

    override fun render() {
        runPendingSceneChange()
        val color = if (StageActivity.getActiveCameraManager()?.previewVisible == true) 0f else 1f
        Gdx.gl20.glClearColor(color, color, color, 0f)
        Gdx.gl20.glClear(GL20.GL_COLOR_BUFFER_BIT)

        if (reloadProject) recreateActors()
        checkNotNull(batch).projectionMatrix = checkNotNull(camera).combined
        shapeRenderer.projectionMatrix = checkNotNull(camera).combined
        if (scene.firstStart) startSceneScripts()

        stageDialog?.let {
            it.onProjectReloaded()
            stageDialog = null
        }
        if (!paused) updateActions()
        if (!finished) {
            activeStage.draw()
            firstFrameDrawn = true
        }

        if (makeScreenshot) takeScreenshot()
        if (axesOn && !finished) display.drawAxes()
        if (PhysicsDebugSettings.Render.RENDER_PHYSIC_OBJECT_LABELING) display.printPhysicsLabelOnScreen()
        if (PhysicsDebugSettings.Render.RENDER_COLLISION_FRAMES && !finished) {
            checkNotNull(physicsWorld).render(checkNotNull(camera).combined)
        }
        if (makeTestPixels) {
            testPixels = ScreenUtils.getFrameBufferPixels(testX, testY, testWidth, testHeight, false)
            makeTestPixels = false
        }
        cameraPositioner.updateCameraPositionForFocusedSprite()
    }

    private fun recreateActors() {
        activeStage.clear()
        _penActor?.dispose()
        _plotActor?.dispose()
        checkNotNull(embroideryPatternManager).clear()
        SoundManager.getInstance().clear()
        gamepadInput.reset()
        physicsWorld = scene.resetPhysicsWorld()
        initActors(activeSprites)
        activeStage.addActor(passepartout)
        initStageInputListener()
        paused = true
        scene.firstStart = true
        reloadProject = false
        cameraPositioner.reset()
    }

    private fun startSceneScripts() {
        for (sprite in activeSprites) {
            sprite.initializeEventThreads(EventId.START)
            sprite.initConditionScriptTriggers()
            sprite.initIfConditionBrickTriggers()
            if (sprite.lookList.isNotEmpty()) {
                sprite.look.lookData = sprite.lookList[0]
            }
        }
        scene.firstStart = false
    }

    private fun updateActions() {
        applyPendingGamepadInput()
        stageExitController.onFrame()
        var deltaTime = Gdx.graphics.deltaTime
        val optimizedDeltaTime = deltaTime / deltaActionTimeDivisor
        val startTime = SystemClock.uptimeMillis()

        while (deltaTime > 0f && !paused) {
            checkNotNull(physicsWorld).step(optimizedDeltaTime)
            activeStage.act(optimizedDeltaTime)
            deltaTime -= optimizedDeltaTime
        }
        val executionTime = SystemClock.uptimeMillis() - startTime
        deltaActionTimeDivisor = if (executionTime <= ACTIONS_COMPUTATION_TIME_MAXIMUM) {
            (deltaActionTimeDivisor + 1f).coerceAtMost(DELTA_ACTIONS_DIVIDER_MAXIMUM)
        } else {
            (deltaActionTimeDivisor - 1f).coerceAtLeast(1f)
        }
    }

    @OptIn(DelicateCoroutinesApi::class)
    private fun takeScreenshot() {
        val editedScene = projectManager.currentlyEditedScene
        val manualScreenshot = File(editedScene.directory, SCREENSHOT_MANUAL_FILE_NAME)
        if (!manualScreenshot.exists() || screenshotName == SCREENSHOT_MANUAL_FILE_NAME) {
            val screenshot = ScreenUtils.getFrameBufferPixels(
                screenshotX, screenshotY, screenshotWidth, screenshotHeight, true
            )
            screenshotSaver.saveScreenshotAndNotify(
                screenshot,
                screenshotName,
                object : ScreenshotSaverCallback {
                    override fun screenshotSaved(success: Boolean) = notifyScreenshotCallbackAndCleanup(success)
                },
                GlobalScope
            )
        }
        val automaticScreenshot = File(editedScene.directory, SCREENSHOT_AUTOMATIC_FILE_NAME)
        if (manualScreenshot.exists() && automaticScreenshot.exists()) {
            automaticScreenshot.delete()
        }
        makeScreenshot = false
    }

    override fun resize(width: Int, height: Int) = Unit

    override fun dispose() {
        if (!finished) finish()
        activeStage.unfocusAll()
        checkNotNull(batch).dispose()
        checkNotNull(font).dispose()
        display.dispose()
        disposeTextures()
        disposeClonedSprites()
        SoundManager.getInstance().clear()
        PhysicsShapeBuilder.getInstance().reset()
        embroideryPatternManager = null
        _penActor?.dispose()
        _plotActor?.dispose()
    }

    open fun finish() {
        finished = true
    }

    open fun requestTakingScreenshot(screenshotName: String, screenshotCallback: ScreenshotSaverCallback) {
        this.screenshotName = screenshotName
        screenshotSaverCallback = screenshotCallback
        makeScreenshot = true
    }

    private fun notifyScreenshotCallbackAndCleanup(success: Boolean) {
        val callback = screenshotSaverCallback
        if (callback != null) {
            callback.screenshotSaved(success)
            screenshotSaverCallback = null
        } else {
            Log.e("StageListener", "Lost reference to screenshot callback")
        }
    }

    open fun getPixels(x: Int, y: Int, width: Int, height: Int): ByteArray {
        testX = x
        testY = y
        testWidth = width
        testHeight = height
        makeTestPixels = true
        while (makeTestPixels) {
            Thread.yield()
        }
        return testPixels.copyOf()
    }

    open fun toggleScreenMode() {
        val project = checkNotNull(project)
        project.screenMode = when (project.screenMode) {
            ScreenModes.MAXIMIZE -> ScreenModes.STRETCH
            ScreenModes.STRETCH -> ScreenModes.MAXIMIZE
        }
        display.initScreenMode(project)
    }

    open fun clearBackground() {
        checkNotNull(_penActor).reset()
        checkNotNull(_plotActor).reset()
    }

    private fun disposeTextures() {
        for (projectScene in checkNotNull(project).sceneList) {
            for (sprite in projectScene.spriteList) {
                for (lookData in sprite.lookList) {
                    lookData.dispose()
                }
            }
        }
    }

    open fun gamepadPressed(buttonType: String) {
        val gamepadEvent = EventWrapper(GamepadEventId(buttonType), false)
        checkNotNull(project).fireToAllSprites(gamepadEvent)
    }

    @VisibleForTesting
    open fun applyPendingGamepadInput() {
        // Each button changes at most once per frame, and only one press per frame starts the scripts
        // for any button, so that the scripts see every press.
        gamepadInput.applyPendingFrameInput({ button -> gamepadUsage.startsAnyButtonScripts(button) }) { button ->
            // The script of the pressed button starts last, so its result stays visible when it
            // changes the same thing as a script for any button in the same object.
            if (gamepadUsage.startsAnyButtonScripts(button)) {
                checkNotNull(project).fireToAllSprites(EventWrapper(AnyGamepadButtonPressedEventId, false))
            }
            checkNotNull(project).fireToAllSprites(EventWrapper(GamepadButtonPressedEventId(button), false))
            stageExitController.onGamepadButtonPressed(button)
        }
    }

    open fun addActor(actor: Actor) {
        activeStage.addActor(actor)
    }

    private fun startSceneCamera() {
        StageActivity.getActiveCameraManager()?.startScene(_sceneRun, scene)
    }

    private fun retireSceneRun(): CameraManager.SceneState {
        // Commit a brick to its run or retire that run first. Never hold this lock over CameraX.
        val outgoing = _sceneRun
        synchronized(outgoing) {
            _sceneRun = CameraManager.SceneState()
        }
        return outgoing
    }

    private fun setSchedulerStateForAllLooks(@ThreadScheduler.SchedulerState state: Int) {
        // A script may already have advanced past the camera brick when another script changed scenes.
        val waitWhile = if (state == ThreadScheduler.RUNNING && _sceneRun.isRestoring) {
            BooleanSupplier(_sceneRun::isRestoring)
        } else {
            null
        }
        for (actor in activeStage.actors) {
            if (actor is Look) actor.setSchedulerState(state, waitWhile)
        }
    }

    open fun setBubbleActorForSprite(sprite: Sprite, showBubbleActor: ShowBubbleActor) {
        addActor(showBubbleActor)
        bubbleActorMap[sprite] = showBubbleActor
    }

    open fun removeBubbleActorForSprite(sprite: Sprite) {
        checkNotNull(getBubbleActorForSprite(sprite)).close()
        checkNotNull(stage).actors.removeValue(getBubbleActorForSprite(sprite), true)
        bubbleActorMap.remove(sprite)
    }

    open fun getBubbleActorForSprite(sprite: Sprite): ShowBubbleActor? = bubbleActorMap[sprite]

    @VisibleForTesting
    open class StageBackup {
        lateinit var sceneRun: CameraManager.SceneState
        lateinit var sprites: MutableList<Sprite>
        lateinit var actors: Array<Actor>
        @JvmField var penActor: PenActor? = null
        @JvmField var plotActor: PlotActor? = null
        @JvmField var embroideryPatternManager: EmbroideryPatternManager? = null
        lateinit var bubbleActorMap: MutableMap<Sprite, ShowBubbleActor>
        lateinit var soundBackupList: MutableList<SoundBackup>
        @JvmField var finished = false
        @JvmField var reloadProject = false
        @JvmField var timeToVibrate = 0L
        @JvmField var physicsWorld: PhysicsWorld? = null
        @JvmField var camera: OrthographicCamera? = null
        @JvmField var spriteToFocusOn: Sprite? = null
        @JvmField var batch: Batch? = null
        @JvmField var font: BitmapFont? = null
        @JvmField var passepartout: Passepartout? = null
        @JvmField var viewPort: Viewport? = null
        @JvmField var axesOn = false
        @JvmField var deltaActionTimeDivisor = 0f
    }

    private fun runPendingSceneChange() {
        val change = pendingSceneChange ?: return
        if (!paused) {
            pendingSceneChange = null
            change.run()
        }
    }

    private fun ownsScene(owner: CameraManager.SceneState) =
        StageActivity.stageListener === this && _sceneRun === owner

    private fun leaveScene(retry: Runnable): Boolean {
        val cameraManager = StageActivity.getActiveCameraManager()
        if (cameraManager != null && !cameraManager.tryBeginSceneExit()) {
            // A torch request or detector update is in progress. Finish this frame with the same owner.
            val owner = _sceneRun
            setSchedulerStateForAllLooks(ThreadScheduler.SUSPENDED)
            pendingSceneChange = Runnable {
                if (ownsScene(owner) && !finished && !reloadProject) {
                    retry.run()
                }
            }
            return false
        }
        try {
            stageExitController.onSceneLeaving(::stopCatchScripts)
            stageBackupMap[scene.name] = saveToBackup()
        } finally {
            cameraManager?.finishSceneExit()
        }
        pause()
        return true
    }

    private fun saveToBackup(): StageBackup {
        val backup = StageBackup()
        backup.sceneRun = retireSceneRun()
        val vibrationManager = StageActivity.getActiveVibrationManager()
        backup.sprites = ArrayList(activeSprites)
        backup.actors = Array(activeStage.actors)
        backup.penActor = _penActor
        backup.plotActor = _plotActor
        backup.bubbleActorMap = HashMap(bubbleActorMap)
        backup.embroideryPatternManager = embroideryPatternManager
        backup.finished = finished
        backup.reloadProject = reloadProject
        if (vibrationManager != null && vibrationManager.hasActiveVibration()) {
            vibrationManager.pause()
            backup.timeToVibrate = vibrationManager.timeToVibrate
            vibrationManager.reset()
        }
        backup.physicsWorld = physicsWorld
        backup.camera = camera
        backup.spriteToFocusOn = cameraPositioner.spriteToFocusOn
        cameraPositioner.reset()
        backup.batch = batch
        backup.font = font
        backup.passepartout = passepartout
        backup.viewPort = viewPort
        backup.axesOn = axesOn
        backup.deltaActionTimeDivisor = deltaActionTimeDivisor
        backup.soundBackupList = ArrayList(SoundManager.getInstance().playingSoundBackups)
        return backup
    }

    private fun restoreFromBackup(backup: StageBackup) {
        val currentSprites = activeSprites
        currentSprites.clear()
        currentSprites.addAll(backup.sprites)
        val vibrationManager = StageActivity.getActiveVibrationManager()
        activeStage.clear()
        for (actor in backup.actors) {
            activeStage.addActor(actor)
        }
        _penActor = backup.penActor
        _plotActor = backup.plotActor
        bubbleActorMap.clear()
        bubbleActorMap.putAll(backup.bubbleActorMap)
        embroideryPatternManager = backup.embroideryPatternManager
        finished = backup.finished
        reloadProject = backup.reloadProject
        if (backup.timeToVibrate > 0 && vibrationManager != null) {
            vibrationManager.timeToVibrate = backup.timeToVibrate
            vibrationManager.resume()
        } else {
            vibrationManager?.pause()
        }
        physicsWorld = backup.physicsWorld
        camera = backup.camera
        cameraPositioner.spriteToFocusOn = backup.spriteToFocusOn
        cameraPositioner.updateCameraPositionForFocusedSprite()
        batch = backup.batch
        font = backup.font
        passepartout = backup.passepartout
        viewPort = backup.viewPort
        axesOn = backup.axesOn
        deltaActionTimeDivisor = backup.deltaActionTimeDivisor
        for (sound in backup.soundBackupList) {
            SoundManager.getInstance().playSoundFileWithStartTime(
                sound.pathToSoundFile, sound.startedBySprite, sound.currentPosition
            )
        }
        initStageInputListener()
    }

    private fun restoreSceneCamera(savedRun: CameraManager.SceneState) {
        val cameraManager = StageActivity.getActiveCameraManager()
        if (cameraManager == null) {
            _sceneRun = savedRun
            return
        }
        // A queued camera brick can see this run as soon as it becomes current.
        val restore = savedRun.beginRestore()
        _sceneRun = savedRun
        cameraManager.continueScene(_sceneRun, restore)
    }

    private fun calculateScreenRatio(): Float {
        val metrics = Resources.getSystem().displayMetrics
        val header = projectManager.currentProject.xmlHeader
        val deviceDiagonal = diagonal(metrics.widthPixels, metrics.heightPixels)
        val creatorDiagonal = diagonal(header.virtualScreenWidth, header.virtualScreenHeight)
        return creatorDiagonal / deviceDiagonal
    }

    private fun diagonal(width: Int, height: Int): Float =
        sqrt(width.toDouble().pow(2) + height.toDouble().pow(2)).toFloat()

    @get:VisibleForTesting
    open val screenshotPath: String get() = scene.directory.absolutePath + "/"

    private inner class StageDisplay {
        lateinit var maxViewPort: Resolution
        private var virtualWidthHalf = 0f
        private var virtualHeightHalf = 0f
        private var virtualWidth = 0f
        private var virtualHeight = 0f
        private lateinit var axes: Texture

        fun createNewStage(project: Project) {
            virtualWidth = project.xmlHeader.virtualScreenWidth.toFloat()
            virtualHeight = project.xmlHeader.virtualScreenHeight.toFloat()
            virtualWidthHalf = virtualWidth / 2
            virtualHeightHalf = virtualHeight / 2

            val stageCamera = OrthographicCamera()
            camera = stageCamera
            cameraPositioner = CameraPositioner(stageCamera, virtualHeightHalf, virtualWidthHalf)
            viewPort = ExtendViewport(virtualWidth, virtualHeight, stageCamera)
            batch = batch?.let { SpriteBatch(SPRITE_BATCH_SIZE, it.shader) } ?: SpriteBatch()
            _stage = Stage(viewPort, batch)
            SensorHandler.timerReferenceValue = SystemClock.uptimeMillis().toDouble()
        }

        fun createOverlays() {
            passepartout = Passepartout(
                ScreenValues.currentScreenResolution.width,
                ScreenValues.currentScreenResolution.height,
                maxViewPort.width,
                maxViewPort.height,
                virtualWidth,
                virtualHeight
            )
            activeStage.addActor(passepartout)
            axes = Texture(Gdx.files.internal("stage/red_pixel.bmp"))
        }

        fun initScreenMode(project: Project) {
            screenshotWidth = ScreenValues.getResolutionForProject(project).width
            screenshotHeight = ScreenValues.getResolutionForProject(project).height
            val camera = checkNotNull(camera)
            when (project.screenMode) {
                ScreenModes.STRETCH -> {
                    screenshotX = 0
                    screenshotY = 0
                    viewPort = ScalingViewport(Scaling.stretch, virtualWidth, virtualHeight, camera)
                    shapeRenderer.identity()
                }
                ScreenModes.MAXIMIZE -> {
                    val xScale = scaleFactor(screenshotWidth, maxViewPort.width)
                    val yScale = scaleFactor(screenshotHeight, maxViewPort.height)
                    screenshotWidth = maxViewPort.width
                    screenshotHeight = maxViewPort.height
                    screenshotX = maxViewPort.offsetX
                    screenshotY = maxViewPort.offsetY
                    viewPort = ExtendViewport(virtualWidth, virtualHeight, camera)
                    shapeRenderer.scale(xScale, yScale, 1f)
                }
            }
            // The video stays fixed on screen when the virtual camera follows a sprite.
            _cameraStage = if (project.isCastProject) {
                null
            } else {
                CameraStage(
                    virtualWidth, virtualHeight,
                    Resolution(screenshotWidth, screenshotHeight, screenshotX, screenshotY),
                    ScreenValues.currentScreenResolution
                )
            }
            checkNotNull(viewPort).update(
                ScreenValues.currentScreenResolution.width,
                ScreenValues.currentScreenResolution.height,
                false
            )
            camera.position.set(0f, 0f, 0f)
            camera.update()
            shapeRenderer.updateMatrices()
        }

        private fun scaleFactor(size: Int, maxSize: Int): Float =
            if (size != maxSize && maxSize > 0) size / maxSize.toFloat() else 1f

        fun printPhysicsLabelOnScreen() {
            val batch = checkNotNull(batch)
            val font = checkNotNull(font)
            batch.projectionMatrix = checkNotNull(camera).combined
            batch.begin()
            for (sprite in activeSprites) {
                if (sprite.look is PhysicsLook) {
                    val body = checkNotNull(physicsWorld).getPhysicsObject(sprite)
                    font.draw(batch, "velocity_x: ${body.velocity.x}", body.x, body.y)
                    font.draw(batch, "velocity_y: ${body.velocity.y}", body.x, body.y + font.xHeight + FONT_OFFSET)
                    font.draw(
                        batch, "angular velocity: ${body.rotationSpeed}", body.x,
                        body.y + font.xHeight * 2 + FONT_OFFSET * 2
                    )
                    font.draw(
                        batch, "direction: ${body.direction}", body.x,
                        body.y + font.xHeight * DIRECTION_LINE + FONT_OFFSET * DIRECTION_LINE
                    )
                }
            }
            batch.end()
        }

        fun dispose() = axes.dispose()

        fun drawAxes() {
            val layout = GlyphLayout()
            val font = checkNotNull(font)
            val batch = checkNotNull(batch)
            layout.setText(font, virtualWidthHalf.toInt().toString())
            batch.projectionMatrix = checkNotNull(camera).combined
            batch.begin()
            batch.draw(axes, -virtualWidthHalf, -AXIS_WIDTH / 2, virtualWidth, AXIS_WIDTH)
            batch.draw(axes, -AXIS_WIDTH / 2, -virtualHeightHalf, AXIS_WIDTH, virtualHeight)
            val fontOffset = layout.height / 2
            font.draw(batch, "-${virtualWidthHalf.toInt()}", -virtualWidthHalf + fontOffset, -fontOffset)
            font.draw(batch, virtualWidthHalf.toInt().toString(), virtualWidthHalf - layout.width - fontOffset, -fontOffset)
            font.draw(batch, "-${virtualHeightHalf.toInt()}", fontOffset, -virtualHeightHalf + layout.height + fontOffset)
            font.draw(batch, virtualHeightHalf.toInt().toString(), fontOffset, virtualHeightHalf - fontOffset)
            font.draw(batch, "0", fontOffset, -fontOffset)
            batch.end()
        }
    }

    private companion object {
        private const val AXIS_WIDTH = 4f
        private const val INITIAL_ACTION_TIME_DIVISOR = 10f
        private const val DELTA_ACTIONS_DIVIDER_MAXIMUM = 50f
        private const val ACTIONS_COMPUTATION_TIME_MAXIMUM = 8
        private const val AXIS_FONT_SIZE_SCALE_FACTOR = 0.025f
        private val AXIS_COLOR = Color(0xff000cff.toInt())
        private const val Z_LAYER_PEN_ACTOR = 1
        private const val Z_LAYER_EMBROIDERY_ACTOR = 2
        private const val SPRITE_BATCH_SIZE = 1000
        private const val FONT_OFFSET = 5
        private const val DIRECTION_LINE = 3
        private val CLONE_NAME_SUFFIX = Regex("-c\\d+$")
    }
}
