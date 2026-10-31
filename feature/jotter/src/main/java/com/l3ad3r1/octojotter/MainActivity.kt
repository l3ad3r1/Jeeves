package com.l3ad3r1.octojotter

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.l3ad3r1.octojotter.ui.NoteApp
import com.l3ad3r1.octojotter.ui.NoteViewModel
import com.l3ad3r1.octojotter.ui.theme.MyApplicationTheme
import androidx.fragment.app.FragmentActivity
import com.jeeves.core.settings.JeevesSettings

class MainActivity : FragmentActivity() {
  private val viewModel: NoteViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    val isEmbedded = intent.getBooleanExtra("EXTRA_EMBEDDED", false)
    if (!isEmbedded) {
      installSplashScreen()
    } else {
      setTheme(R.style.Theme_MyApplication)
    }
    super.onCreate(savedInstanceState)
    if (isEmbedded) {
      @Suppress("DEPRECATION")
      overridePendingTransition(0, 0)
    }
    if (savedInstanceState == null) {
      handleSharedText(intent)
    }
    // Only on a fresh start: after rotation the editor is already restored by navigation state.
    val initialNoteId = if (savedInstanceState == null) {
      intent.getIntExtra(EXTRA_OPEN_NOTE_ID, -1).takeIf { it > 0 }
    } else {
      null
    }
    enableEdgeToEdge()
    setContent {
      val themeMode by viewModel.themeMode.collectAsState()
      val fontFamily by JeevesSettings.fontFamilyFlow(this)
        .collectAsState(initial = JeevesSettings.fontFamily(this))
      val fontScalePercent by JeevesSettings.fontScalePercentFlow(this)
        .collectAsState(initial = JeevesSettings.fontScalePercent(this))
      MyApplicationTheme(
        darkTheme = themeMode != JeevesSettings.THEME_LIGHT,
        fontFamilyName = fontFamily,
        fontScalePercent = fontScalePercent,
      ) {
        NoteApp(viewModel = viewModel, initialNoteId = initialNoteId)
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleSharedText(intent)
  }

  private fun handleSharedText(intent: Intent?) {
    if (intent?.action != Intent.ACTION_SEND) return
    if (!intent.type.orEmpty().startsWith("text/")) return
    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
    if (sharedText.isBlank()) return
    val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
    viewModel.createNoteFromShare(
      title = subject.ifBlank { sharedText.lineSequence().firstOrNull()?.take(60).orEmpty() },
      sharedText = sharedText
    )
  }

  companion object {
    /** Int note id to open in the editor on start (Jeeves Library search). */
    const val EXTRA_OPEN_NOTE_ID = "EXTRA_OPEN_NOTE_ID"
  }
}
