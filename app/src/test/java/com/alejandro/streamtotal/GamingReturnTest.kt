package com.alejandro.streamtotal

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h780dp")
@LooperMode(LooperMode.Mode.PAUSED)
class GamingReturnTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun quickSetupInGamingKeepsChannelAndEnablesBothServices() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        try {
            val prefs = activity.getSharedPreferences("quick_test", Context.MODE_PRIVATE)
            AlertOptions(youtube = "@Example", googleKey = "invalid test").save(prefs)
            activity.setContent { StudioScreen(prefs) }
            ui.onNodeWithText("Activar contador y avisos").performScrollTo().performClick()
            ui.onNodeWithText("Contador y avisos activados").assertExists()
            val saved = alertOptions(prefs)
            org.junit.Assert.assertTrue(saved.checkVideo && saved.enabled && saved.gameChat)
            org.junit.Assert.assertEquals("@Example", saved.youtube)
            assertFalse(ScreenStreamService.state.value.running)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun topTabDuringChatTrialKeepsGamingAndCanRepeat() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        try {
            val settings = activity.getSharedPreferences("navigation_test", Context.MODE_PRIVATE)
            // Internal space makes the API key invalid before any network request.
            AlertOptions(enabled = true, readChat = true, youtube = "@Example",
                googleKey = "invalid test", checkVideo = true).save(settings)
            activity.setContent { StudioScreen(settings) }
            ui.onNodeWithText("Estudio de pantalla").assertIsDisplayed()
            repeat(2) {
                ui.onNodeWithText("Alertas").performClick()
                ui.onNodeWithText("Probar chat real", substring = true).performScrollTo().performClick()
                ui.onNodeWithText("Detener prueba", substring = true).assertExists()
                ui.onNodeWithText("Gaming").performClick()
                ui.onNodeWithText("Estudio de pantalla").assertIsDisplayed()
                ui.onNodeWithText("Inicio seguro").assertExists()
                ui.onNodeWithText("Detener prueba", substring = true).assertDoesNotExist()
                assertFalse(activity.isFinishing)
                assertFalse(ScreenStreamService.state.value.running)
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
