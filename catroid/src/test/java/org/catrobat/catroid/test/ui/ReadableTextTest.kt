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
package org.catrobat.catroid.test.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.DisplayMetrics
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.Spinner
import android.widget.TextView
import androidx.annotation.LayoutRes
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.common.SharedPreferenceKeys.DEVICE_LANGUAGE
import org.catrobat.catroid.common.SharedPreferenceKeys.LANGUAGE_TAGS
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.bricks.Brick.BrickField
import org.catrobat.catroid.content.bricks.BrickBaseType
import org.catrobat.catroid.content.bricks.BroadcastBrick
import org.catrobat.catroid.content.bricks.NoteBrick
import org.catrobat.catroid.content.bricks.SayBubbleBrick
import org.catrobat.catroid.content.bricks.SetNfcTagBrick
import org.catrobat.catroid.content.bricks.SetPhysicsObjectTypeBrick
import org.catrobat.catroid.content.bricks.SetVariableBrick
import org.catrobat.catroid.content.bricks.ThinkBubbleBrick
import org.catrobat.catroid.content.bricks.UserDefinedBrick
import org.catrobat.catroid.content.bricks.UserDefinedReceiverBrick
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaEditorEditText
import org.catrobat.catroid.formulaeditor.UndoState
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.ui.BrickLayout
import org.catrobat.catroid.ui.adapter.UserListValuesAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/** Measures with real fonts that texts can be read completely on a phone, 360 dp wide. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReadableTextTest {

    private lateinit var sprite: Sprite

    @Before
    fun setUp() {
        val project = Project(ApplicationProvider.getApplicationContext(), "ReadableTextTest")
        sprite = Sprite("Sprite")
        project.defaultScene.addSprite(sprite)
        ProjectManager.getInstance().currentProject = project
        ProjectManager.getInstance().currentSprite = sprite
        ProjectManager.getInstance().currentlyEditedScene = project.defaultScene
    }

    @Test
    fun `all parts of every brick are visible in languages with long texts`() {
        assertEquals(emptyList<String>(), LANGUAGES_WITH_LONG_TEXTS.flatMap { hiddenPartsOfBricks(phone(it)) })
    }

    @Test
    fun `all parts of every brick are visible with large text and category icons`() {
        val context = phone("de").apply {
            theme.applyStyle(R.style.FontSizeLarge, true)
            theme.applyStyle(R.style.CategoryIconVisible, true)
        }

        assertEquals(emptyList<String>(), hiddenPartsOfBricks(context))
    }

    @Test
    fun `a brick that fits on one line keeps its single line`() {
        val (label, field) = inflate(phone("en"), R.layout.brick_change_x).brickParts()

        assertTrue(label.isOnSameLineAs(field))
    }

    @Test
    fun `each color name stays next to its field`() {
        val separated = LANGUAGES_WITH_LONG_TEXTS.flatMap { language ->
            val parts = inflate(phone(language), R.layout.brick_set_pen_color).brickParts()
            parts.zipWithNext()
                .filter { (label, field) -> !label.isField() && field.isField() && !label.isOnSameLineAs(field) }
                .map { (label, _) -> "$language: ${(label as TextView).text}" }
        }

        assertEquals(emptyList<String>(), separated)
    }

    @Test
    fun `a long label of a user defined brick is complete`() {
        val brick = UserDefinedBrick().apply {
            addLabel(LONG_TEXT)
            addInput("Speed")
        }

        assertEquals(emptyList<String>(), brick.layOut(activity("en")).hiddenParts())
    }

    @Test
    fun `dropdowns of bricks show long texts completely`() {
        val message = BroadcastBrick(LONG_TEXT)
        val variable = SetVariableBrick().apply { userVariable = UserVariable(LONG_TEXT) }
        sprite.addUserVariable(variable.userVariable)
        ProjectManager.getInstance().currentProject.broadcastMessageContainer.addBroadcastMessage(LONG_TEXT)

        val cutOff = listOf(message, variable).flatMap { cutOffItems(it, phone("en")) } +
            cutOffItems(SetPhysicsObjectTypeBrick(), phone("de")) +
            cutOffItems(UserDefinedReceiverBrick(UserDefinedBrick()), activity("ta"))

        assertEquals(emptyList<String>(), cutOff)
    }

    @Test
    fun `the formula editor shows long names of variables and lists completely`() {
        val context = phone("de")
        val cutOff = listOf(R.layout.view_holder_variable, R.layout.view_holder_list).flatMap { row ->
            listOf("Geschwindigkeit", LONG_TEXT).filter { name ->
                val view = LayoutInflater.from(context).inflate(row, null)
                view.findViewById<TextView>(R.id.title_view).text = name
                view.findViewById<TextView>(R.id.value_view)?.text = LONG_TEXT
                view.findViewById<Spinner>(R.id.spinner)?.adapter = UserListValuesAdapter(context, listOf(LONG_TEXT))
                view.layOut()
                view.findViewById<TextView>(R.id.title_view).isCutOff()
            }
        }

        assertEquals(emptyList<String>(), cutOff)
    }

    @Test
    fun `the formula stays visible next to a brick with a very long name`() {
        val scrollsAndVisibleLines = listOf("Speed", LONG_TEXT, "$LONG_TEXT $LONG_TEXT").map { name ->
            val editor = formulaEditor(name).apply { enterFormula("123456") }
            val brickScrolls = editor.findViewById<View>(R.id.formula_editor_brick_scroll_view).canScrollVertically(1)
            brickScrolls to editor.formulaField().visibleLines()
        }

        assertEquals(listOf(false to 1, true to 1, true to 1), scrollsAndVisibleLines)
    }

    @Test
    fun `every line of a formula with colors or tall letters fits next to a brick with a very long name`() {
        val editor = formulaEditor("$LONG_TEXT $LONG_TEXT")

        val cutOffFormulas = listOf("123456", "#FF0000", "မြန်မာစာ", "$LONG_TEXT မြန်မာစာ", "123456").filterNot { formula ->
            editor.enterFormula(formula)
            editor.formulaField().run { tallestLine() <= height - compoundPaddingTop - compoundPaddingBottom }
        }

        assertEquals(emptyList<String>(), cutOffFormulas)
    }

    @Test
    fun `a brick has the whole formula editor if it replaces the formula and the keyboard`() {
        val editor = formulaEditor("$LONG_TEXT $LONG_TEXT").apply {
            formulaField().visibility = View.GONE
            findViewById<View>(R.id.formula_editor_keyboardview).visibility = View.GONE
            layOut(MeasureSpec.makeMeasureSpec(SMALL_EDITOR_HEIGHT, MeasureSpec.EXACTLY))
        }

        assertFalse(editor.findViewById<View>(R.id.formula_editor_brick_scroll_view).canScrollVertically(1))
    }

    @Test
    fun `typed texts use up to three lines and end with an ellipsis if they are longer`() {
        val context = phone("en")
        fun linesAndEllipsis(text: String) = listOf(
            NoteBrick(text) to R.id.brick_note_edit_text,
            SayBubbleBrick(text) to R.id.brick_bubble_edit_text,
            ThinkBubbleBrick(text) to R.id.brick_bubble_edit_text,
            SetNfcTagBrick(text) to R.id.brick_set_nfc_tag_edit_text
        ).map { (brick, field) ->
            val textView = brick.layOut(context).findViewById<TextView>(field)
            textView.visibleLines() to textView.endsWithEllipsis()
        }

        assertEquals(List(4) { 1 to false }, linesAndEllipsis("Hi"))
        assertEquals(List(4) { 3 to true }, linesAndEllipsis(LONG_TEXT.repeat(10)))
    }

    @Test
    fun `the keys of the formula editor show their complete text in every language`() {
        val cutOff = LANGUAGE_TAGS.filter { it != DEVICE_LANGUAGE }.flatMap { language ->
            val context = phone(language).apply { theme.applyStyle(R.style.FontSizeLarge, true) }
            val keyboard = LayoutInflater.from(context).inflate(R.layout.formula_editor_keyboard, null)
            keyboard.layOut(MeasureSpec.makeMeasureSpec(KEYBOARD_HEIGHT, MeasureSpec.EXACTLY))
            keyboard.descendants().filterIsInstance<TextView>().filter { it.isCutOff() }.map { "$language: ${it.text}" }
        }

        assertEquals(emptyList<String>(), cutOff)
    }

    private fun hiddenPartsOfBricks(context: Context): List<String> {
        val language = context.resources.configuration.locales[0]
        return R.layout::class.java.fields.filter { it.name.startsWith("brick_") }.flatMap { layout ->
            inflate(context, layout.getInt(null)).hiddenParts().map { "$language ${layout.name}: $it" }
        }
    }

    private fun View.hiddenParts(): List<String> = descendants().filterIsInstance<BrickLayout>().flatMap { brick ->
        brick.brickParts()
            .filter { it.isOutside(brick) || it is TextView && !it.isField() && it.isCutOff() }
            .map { (it as? TextView)?.text?.toString() ?: it.javaClass.simpleName }
    }

    /** Right-to-left languages mirror the whole brick, so the end of a line is on the right for them as well. */
    private fun View.isOutside(brick: BrickLayout): Boolean =
        width <= 0 || height <= 0 || right > brick.width - brick.paddingRight

    private fun cutOffItems(brick: BrickBaseType, context: Context): List<String> {
        val spinner = brick.layOut(context).descendants().filterIsInstance<Spinner>().first()
        val width = MeasureSpec.makeMeasureSpec(spinner.width - spinner.paddingLeft - spinner.paddingRight, MeasureSpec.EXACTLY)

        return (0 until spinner.adapter.count).flatMap { position ->
            listOf(
                spinner.adapter.getView(position, null, spinner),
                spinner.adapter.getDropDownView(position, null, spinner)
            )
        }.filterIsInstance<TextView>().onEach { item ->
            item.measure(width, ViewGroup.getChildMeasureSpec(ANY_HEIGHT, 0, item.layoutParams.height))
            item.layout(0, 0, item.measuredWidth, item.measuredHeight)
        }.filter { it.isCutOff() }.map { it.text.toString() }
    }

    private fun BrickBaseType.layOut(context: Context): View = getView(context).apply { layOut() }

    private fun inflate(context: Context, @LayoutRes layout: Int): View =
        LayoutInflater.from(context).inflate(layout, null).apply { layOut() }

    private fun View.layOut(height: Int = ANY_HEIGHT) {
        measure(MeasureSpec.makeMeasureSpec(SCREEN_WIDTH, MeasureSpec.EXACTLY), height)
        layout(0, 0, measuredWidth, measuredHeight)
    }

    private fun View.descendants(): List<View> =
        listOf(this) + ((this as? ViewGroup)?.children()?.flatMap { it.descendants() } ?: emptyList())

    private fun ViewGroup.children(): List<View> = (0 until childCount).map { getChildAt(it) }

    private fun View.brickParts(): List<View> =
        descendants().filterIsInstance<BrickLayout>().single().children()
            .filter { it.visibility == View.VISIBLE && !it.showsNothing() }

    private fun View.isOnSameLineAs(other: View): Boolean = top < other.bottom && other.top < bottom

    private fun View.isField(): Boolean = this is TextView && minWidth > 0

    /** A label without text or the container of a hidden category icon. */
    private fun View.showsNothing(): Boolean = when (this) {
        is TextView -> !isField() && text.isEmpty()
        is Spinner -> false
        is ViewGroup -> children().none { it.visibility == View.VISIBLE }
        else -> false
    }

    private fun TextView.isCutOff(): Boolean {
        val availableWidth = width - compoundPaddingLeft - compoundPaddingRight
        val fitsWidth = (0 until layout.lineCount).all { layout.getLineMax(it) <= availableWidth + 1 }
        val fitsHeight = layout.height <= height - compoundPaddingTop - compoundPaddingBottom
        return !fitsWidth || !fitsHeight || endsWithEllipsis()
    }

    private fun TextView.endsWithEllipsis(): Boolean = (0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 }

    /** The formula editor for a brick with this variable, on a small phone with large text. */
    private fun formulaEditor(variableName: String): View {
        val context = phone("en").apply { theme.applyStyle(R.style.FontSizeLarge, true) }
        val brick = SetVariableBrick().apply { userVariable = UserVariable(variableName) }
        sprite.addUserVariable(brick.userVariable)
        return LayoutInflater.from(context).inflate(R.layout.fragment_formula_editor, null).apply {
            findViewById<ViewGroup>(R.id.formula_editor_brick_space).addView(brick.getView(context))
        }
    }

    private fun View.formulaField(): FormulaEditorEditText = findViewById(R.id.formula_editor_edit_field)

    private fun View.enterFormula(formula: String) {
        formulaField().enterNewFormula(UndoState(Formula(formula).internFormulaState, BrickField.VARIABLE))
        layOut(MeasureSpec.makeMeasureSpec(SMALL_EDITOR_HEIGHT, MeasureSpec.EXACTLY))
    }

    private fun TextView.visibleLines(): Int =
        (0 until layout.lineCount).count { layout.getLineBottom(it) <= height - compoundPaddingTop - compoundPaddingBottom }

    private fun TextView.tallestLine(): Int =
        (0 until layout.lineCount).maxOf { layout.getLineBottom(it) - layout.getLineTop(it) }

    private fun phone(language: String): Context {
        val application = ApplicationProvider.getApplicationContext<Context>()
        val configuration = Configuration(application.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(language))
            densityDpi = DisplayMetrics.DENSITY_MEDIUM
            screenWidthDp = SCREEN_WIDTH
        }
        return ContextThemeWrapper(application.createConfigurationContext(configuration), R.style.Catroid)
    }

    /** User defined bricks need an activity as context. */
    private fun activity(language: String): Context {
        RuntimeEnvironment.setQualifiers("$language-w${SCREEN_WIDTH}dp-mdpi")
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.Catroid)
        return controller.setup().get()
    }

    private companion object {
        /** On a medium density screen, 1 dp is 1 pixel. */
        const val SCREEN_WIDTH = 360
        /** Height of the formula editor below the toolbar on a small phone. */
        const val SMALL_EDITOR_HEIGHT = 540
        const val KEYBOARD_HEIGHT = 330
        const val LONG_TEXT = "The speed of the red spaceship after it has passed the second planet"
        val ANY_HEIGHT = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val LANGUAGES_WITH_LONG_TEXTS = listOf("en", "de", "fr", "el", "ta", "ml", "ar")
    }
}
