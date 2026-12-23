package ru.school.timetable.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ru.school.timetable.R
import ru.school.timetable.ui.screens.AnalyticsScreen
import ru.school.timetable.ui.screens.DiagnosticsScreen
import ru.school.timetable.ui.screens.EditorScreen
import ru.school.timetable.ui.screens.ExceptionsScreen
import ru.school.timetable.ui.screens.HomeScreen
import ru.school.timetable.ui.screens.HomeworkScreen
import ru.school.timetable.ui.screens.ImportScreen
import ru.school.timetable.ui.screens.NotesScreen
import ru.school.timetable.ui.screens.OnboardingScreen
import ru.school.timetable.ui.screens.SettingsScreen
import ru.school.timetable.ui.screens.TeachersScreen
import ru.school.timetable.ui.screens.WeekTemplatesScreen

private enum class Destination {
    HOME,
    EDITOR,
    HOMEWORK,
    SETTINGS,
    EXCEPTIONS,
    DIAGNOSTICS,
    NOTES,
    TEACHERS,
    ANALYTICS,
    IMPORT,
    WEEK_TEMPLATES,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(viewModel: MainViewModel) {
    val timetable by viewModel.timetable.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    LifecycleResumeEffect(Unit) {
        viewModel.ensureLiveService()
        onPauseOrDispose { }
    }

    if (timetable == null) {
        LoadingScreen()
        return
    }

    if (!settings.onboardingCompleted) {
        OnboardingScreen(viewModel = viewModel)
        return
    }

    var destinationName by rememberSaveable { mutableStateOf(Destination.HOME.name) }
    val destination = runCatching { Destination.valueOf(destinationName) }
        .getOrDefault(Destination.HOME)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showMessage: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    val title = when (destination) {
        Destination.HOME -> stringResource(R.string.nav_schedule)
        Destination.EDITOR -> stringResource(R.string.nav_editor)
        Destination.HOMEWORK -> stringResource(R.string.homework_title)
        Destination.SETTINGS -> stringResource(R.string.nav_settings)
        Destination.EXCEPTIONS -> stringResource(R.string.exceptions_title)
        Destination.DIAGNOSTICS -> stringResource(R.string.diagnostics_title)
        Destination.NOTES -> stringResource(R.string.notes_title)
        Destination.TEACHERS -> stringResource(R.string.teachers_title)
        Destination.ANALYTICS -> stringResource(R.string.analytics_title)
        Destination.IMPORT -> stringResource(R.string.import_title)
        Destination.WEEK_TEMPLATES -> stringResource(R.string.week_templates_title)
    }
    val isSecondary = destination == Destination.EXCEPTIONS ||
        destination == Destination.DIAGNOSTICS ||
        destination == Destination.NOTES ||
        destination == Destination.TEACHERS ||
        destination == Destination.ANALYTICS ||
        destination == Destination.IMPORT ||
        destination == Destination.WEEK_TEMPLATES

    // Системная «Назад» на вложенных экранах возвращает в настройки. На
    // основных вкладках обработчик выключен, чтобы работало штатное закрытие.
    BackHandler(enabled = isSecondary) {
        destinationName = Destination.SETTINGS.name
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (isSecondary) {
                        IconButton(onClick = { destinationName = Destination.SETTINGS.name }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = destination == Destination.HOME,
                    onClick = { destinationName = Destination.HOME.name },
                    icon = { Icon(Icons.Default.Home, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_schedule)) },
                )
                NavigationBarItem(
                    selected = destination == Destination.EDITOR,
                    onClick = { destinationName = Destination.EDITOR.name },
                    icon = { Icon(Icons.Default.Edit, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_editor)) },
                )
                NavigationBarItem(
                    selected = destination == Destination.HOMEWORK,
                    onClick = { destinationName = Destination.HOMEWORK.name },
                    icon = { Icon(Icons.Default.DateRange, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_homework)) },
                )
                NavigationBarItem(
                    selected = destination == Destination.SETTINGS ||
                        destination == Destination.EXCEPTIONS ||
                        destination == Destination.DIAGNOSTICS ||
                        destination == Destination.NOTES ||
                        destination == Destination.TEACHERS ||
                        destination == Destination.ANALYTICS ||
                        destination == Destination.IMPORT ||
                        destination == Destination.WEEK_TEMPLATES,
                    onClick = { destinationName = Destination.SETTINGS.name },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_settings)) },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (destination) {
                Destination.HOME -> HomeScreen(
                    viewModel = viewModel,
                    onOpenEditor = { destinationName = Destination.EDITOR.name },
                    onOpenSettings = { destinationName = Destination.SETTINGS.name },
                    onOpenHomework = { destinationName = Destination.HOMEWORK.name },
                    onOpenAnalytics = { destinationName = Destination.ANALYTICS.name },
                )

                Destination.EDITOR -> EditorScreen(
                    viewModel = viewModel,
                    showMessage = showMessage,
                )

                Destination.HOMEWORK -> HomeworkScreen(
                    viewModel = viewModel,
                    showMessage = showMessage,
                )

                Destination.SETTINGS -> SettingsScreen(
                    viewModel = viewModel,
                    showMessage = showMessage,
                    onOpenExceptions = { destinationName = Destination.EXCEPTIONS.name },
                    onOpenDiagnostics = { destinationName = Destination.DIAGNOSTICS.name },
                    onOpenNotes = { destinationName = Destination.NOTES.name },
                    onOpenTeachers = { destinationName = Destination.TEACHERS.name },
                    onOpenAnalytics = { destinationName = Destination.ANALYTICS.name },
                    onOpenImport = { destinationName = Destination.IMPORT.name },
                    onOpenWeekTemplates = { destinationName = Destination.WEEK_TEMPLATES.name },
                )

                Destination.EXCEPTIONS -> ExceptionsScreen(
                    viewModel = viewModel,
                    showMessage = showMessage,
                )

                Destination.DIAGNOSTICS -> DiagnosticsScreen(
                    viewModel = viewModel,
                    showMessage = showMessage,
                )

                Destination.NOTES -> NotesScreen(
                    viewModel = viewModel,
                    showMessage = showMessage,
                )

                Destination.TEACHERS -> TeachersScreen(
                    viewModel = viewModel,
                    showMessage = showMessage,
                )

                Destination.ANALYTICS -> AnalyticsScreen(viewModel = viewModel)

                Destination.IMPORT -> ImportScreen(
                    viewModel = viewModel,
                    showMessage = showMessage,
                )

                Destination.WEEK_TEMPLATES -> WeekTemplatesScreen(
                    viewModel = viewModel,
                    showMessage = showMessage,
                )
            }
        }
    }
}

@Composable
private fun LoadingScreen() {
    Surface(color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    }
}
