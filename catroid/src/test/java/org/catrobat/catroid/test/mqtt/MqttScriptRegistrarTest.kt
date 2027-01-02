/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2027 The Catrobat Team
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

package org.catrobat.catroid.test.mqtt

import org.catrobat.catroid.content.MqttScript
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.devices.mqtt.MqttManager
import org.catrobat.catroid.devices.mqtt.MqttScriptRegistrar
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.stage.StageListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class MqttScriptRegistrarTest {

    private lateinit var fakeClient: FakeMqttClient
    private lateinit var manager: MqttManager
    private lateinit var project: Project
    private lateinit var scene: Scene
    private var previousStageListener: StageListener? = null

    @Before
    fun setUp() {
        fakeClient = FakeMqttClient()
        manager = MqttManager(FakeMqttClientFactory(fakeClient), { it.run() }) { it.run() }
        manager.connect(TEST_CONFIG)
        project = Project()
        scene = Scene("scene", project)
        project.addScene(scene)
        previousStageListener = StageActivity.stageListener
    }

    @After
    fun tearDown() {
        StageActivity.stageListener = previousStageListener
    }

    private fun stageWith(sprites: List<Sprite>) {
        val stageListener = mock(StageListener::class.java)
        `when`(stageListener.spritesFromStage).thenReturn(sprites)
        StageActivity.stageListener = stageListener
    }

    private fun receiverSprite(
        name: String,
        topic: String,
        commentedOut: Boolean = false,
        inScene: Boolean = true
    ): Pair<Sprite, UserVariable> {
        val payload = UserVariable("payload")
        val sprite = Sprite(name).apply { addUserVariable(payload) }
        val script = MqttScript(topic).apply {
            payloadVariable = payload
            isCommentedOut = commentedOut
        }
        sprite.addScript(script)
        if (inScene) {
            scene.addSprite(sprite)
        }
        return sprite to payload
    }

    private fun receive(topic: String, payload: String) {
        fakeClient.deliver(topic, payload)
        manager.dispatchPendingMessages()
    }

    @Test
    fun testRuntimeCloneGetsTheMessageInItsOwnVariable() {
        val (original, originalPayload) = receiverSprite("original", "game/start")
        // Runtime clones live only on the stage, never in the scene's sprite list.
        val (clone, clonePayload) = receiverSprite("original-clone", "game/start", inScene = false)
        stageWith(listOf(original, clone))
        MqttScriptRegistrar(manager, TEST_CONFIG).registerScriptsOf(project)

        receive("game/start", "GO")

        assertEquals("GO", originalPayload.value)
        assertEquals("GO", clonePayload.value)
    }

    @Test
    fun testLateRegistrationCannotSubscribeTheNextStageToTheOldProject() {
        receiverSprite("old", "game/old")
        val registrar = MqttScriptRegistrar(manager, TEST_CONFIG)
        manager.disconnect()
        assertTrue(manager.connect(TEST_CONFIG))
        registrar.registerScriptsOf(project)
        assertTrue(manager.registeredTopics.isEmpty())
        assertTrue(fakeClient.subscribedTopics.isEmpty())
    }

    @Test
    fun testEmptyMessageClearsPreviousPayloadAndSetsConcreteTopic() {
        val (sprite, payload) = receiverSprite("player", "game/+")
        val topic = UserVariable("topic")
        sprite.addUserVariable(topic)
        (sprite.scriptList.single() as MqttScript).topicVariable = topic
        stageWith(listOf(sprite))
        MqttScriptRegistrar(manager, TEST_CONFIG).registerScriptsOf(project)

        receive("game/alex", "online")
        assertEquals("online", payload.value)
        receive("game/sam", "")
        assertEquals("", payload.value)
        assertEquals("game/sam", topic.value)
    }

    @Test
    fun testReceiversSharingATopicSubscribeOnce() {
        receiverSprite("a", "game/start")
        receiverSprite("b", "game/start")
        MqttScriptRegistrar(manager, TEST_CONFIG).registerScriptsOf(project)

        assertEquals(listOf("game/start"), fakeClient.subscribedTopics)
        assertEquals(setOf("game/start"), manager.registeredTopics)
    }

    @Test
    fun testCommentedOutReceiverIsNeitherSubscribedNorBound() {
        val (_, disabledPayload) = receiverSprite("disabled", "home/score", commentedOut = true)
        receiverSprite("active", "home/other")
        MqttScriptRegistrar(manager, TEST_CONFIG).registerScriptsOf(project)

        receive("home/score", "99")

        assertEquals(listOf("home/other"), fakeClient.subscribedTopics)
        assertTrue(disabledPayload.value != "99")
    }
}
