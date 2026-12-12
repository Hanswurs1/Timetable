package ru.school.timetable

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.school.timetable.data.prefs.AppLanguage
import ru.school.timetable.data.prefs.AppLocale
import ru.school.timetable.notifications.NotificationChannels
import ru.school.timetable.ui.AppRoot
import ru.school.timetable.ui.MainViewModel
import ru.school.timetable.ui.theme.TimetableTheme
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var attachedLanguage: AppLanguage

    private val viewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application as TimetableApp)
    }

    override fun attachBaseContext(newBase: Context) {
        attachedLanguage = AppLocale.read(newBase)
        super.attachBaseContext(AppLocale.wrap(newBase, attachedLanguage))
        Locale.setDefault(AppLocale.localeOf(newBase, attachedLanguage))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        NotificationChannels.ensure(this)
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            LaunchedEffect(settings.language) {
                if (settings.language != attachedLanguage) {
                    AppLocale.persist(applicationContext, settings.language)
                    recreate()
                }
            }
            TimetableTheme(settings = settings) {
                AppRoot(viewModel = viewModel)
            }
        }
    }
}
