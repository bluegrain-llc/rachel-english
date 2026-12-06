package com.rachelenglish.companion

import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.heading
import com.rachelenglish.companion.ui.components.AcademyTopBar
import com.rachelenglish.companion.ui.components.AcademyNavigationPane
import com.rachelenglish.companion.ui.components.ScreenHeading
import com.rachelenglish.companion.ui.components.StudySearchField
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.setContent
import com.rachelenglish.companion.domain.*
import com.rachelenglish.companion.data.download.resumeSignInDownloads
import com.rachelenglish.companion.ui.studyNavigationHistory
import com.rachelenglish.companion.ui.library.*
import com.rachelenglish.companion.ui.lesson.LessonScreen
import com.rachelenglish.companion.ui.lesson.PlaybackMiniPlayer
import com.rachelenglish.companion.ui.theme.AcademyTheme
import com.rachelenglish.companion.ui.theme.AcademyLessonTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
        setContent { AcademyTheme { AcademyApp(application as AcademyApplication) } }
    }
}

private fun currentLessonRoute(route: String) = route.startsWith("lesson:")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AcademyApp(graph: AcademyApplication) {
    val repository = graph.repository
    val state by repository.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val snackbar = remember { SnackbarHostState() }
    val screenStates = rememberSaveableStateHolder()
    val history = rememberSaveable(saver = listSaver(save = { it.toList() }, restore = { it.toMutableStateList() })) { mutableStateListOf("dashboard") }
    val route = history.lastOrNull() ?: "dashboard"
    var webUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var signingIn by rememberSaveable { mutableStateOf(false) }
    var contentLoading by remember { mutableStateOf(false) }
    var importFailure by rememberSaveable { mutableStateOf<String?>(null) }
    var startupFailure by rememberSaveable { mutableStateOf<String?>(null) }

    fun runAction(action: suspend () -> Unit) {
        scope.launch { try { action() } catch (_: CancellationException) { } catch (e: Exception) { repository.showError(e.message ?: "This action could not be completed. Try again.") } }
    }
    fun navigate(destination: String) {
        if (destination != route) {
            if (currentLessonRoute(route)) graph.playback.state.value.takeIf { it.video }?.let { graph.playback.stop() }
            val updated = studyNavigationHistory(history.toList(), destination)
            history.clear()
            history.addAll(updated)
        }
        scope.launch { drawer.close() }
    }
    fun openLesson(lesson: Lesson) {
        navigate("lesson:${lesson.id}")
        runAction { repository.selectLesson(lesson.id) }
    }
    fun openWebsite(url: String, login: Boolean = false) {
        graph.playback.stop()
        scope.launch { drawer.close() }
        if (url.startsWith("https://")) { webUrl = url; signingIn = login }
        else try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {
            if (url.startsWith("mailto:")) {
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Academy support", url.removePrefix("mailto:").substringBefore('?')))
                runAction { repository.showError("Support email address copied. Paste it into your email app.") }
            } else runAction { repository.showError("No app can open this link.") }
        }
    }
    fun signIn() {
        // Save the browser intent before any suspension so recreation can resume preparation.
        openWebsite("https://www.rachelsenglishacademy.com/users/sign_in", true)
    }
    fun refresh(afterSignIn: Boolean = false) {
        importFailure = null
        graph.applicationScope.launch {
            try { repository.refresh(); graph.courseDownloads.reconcile(); if (afterSignIn) graph.courseDownloads.resumeAfterSignIn(); graph.courseDownloads.prepareLibrary() }
            catch (_: CancellationException) { }
            catch (e: Exception) { repository.showError(e.message ?: "Could not import your courses. Try again.") }
        }
    }
    fun signOut(remove: Boolean) = graph.applicationScope.launch {
        try {
            withContext(NonCancellable) {
                graph.courseDownloads.pauseAll(); graph.playback.stop()
                if (remove) graph.courseDownloads.removeAllMaterials()
                repository.source.clearSession()
                repository.signOut(remove)
            }
            importFailure = null; history.clear(); history.add("dashboard")
        } catch (e: Exception) { repository.showError(e.message ?: "Could not sign out. Try again.") }
    }
    fun openContentLink(url: String) {
        val uri = Uri.parse(url)
        val id = if (uri.host in setOf("www.rachelsenglishacademy.com", "rachelsenglishacademy.com") && uri.path.orEmpty().startsWith("/courses/take/")) uri.lastPathSegment?.substringBefore('-')?.toLongOrNull() else null
        val target = id?.let(state::lesson)
        if (target != null) openLesson(target) else openWebsite(url)
    }
    fun storageSettings() {
        try { context.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) }
        catch (_: Exception) { try { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) } catch (_: Exception) { runAction { repository.showError("Open Android Settings to manage device storage.") } } }
    }

    LaunchedEffect(state.error) {
        state.error?.let { if (!state.initialised) startupFailure = it else if (!state.signedIn) importFailure = it; snackbar.showSnackbar(it, actionLabel = "Dismiss"); repository.showError(null) }
    }
    val currentLesson = route.takeIf { it.startsWith("lesson:") }?.substringAfter(':')?.toLongOrNull()?.let(state::lesson)
    val openedCourse = currentLesson?.courseId?.let(state::course)
        ?: route.takeIf { it.startsWith("course:") }?.substringAfter(':')?.toLongOrNull()?.let(state::course)
    LaunchedEffect(openedCourse?.id, openedCourse?.lessons, state.library.accountId, state.signedIn, state.local.automaticDownloads, state.local.downloadVideos) {
        openedCourse?.let { course ->
            // Application scope keeps preparation independent of screen changes. Failures belong in settings.
            graph.applicationScope.launch {
                try { graph.courseDownloads.prepareCourse(course.id) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { android.util.Log.w("OfflineCourses", "Could not prepare course ${course.id}", e) }
            }
        }
    }
    LaunchedEffect(currentLesson?.id, state.signedIn) {
        if (currentLesson != null && state.signedIn) {
            contentLoading = true
            try { repository.contentFor(currentLesson.id) }
            catch (_: CancellationException) { }
            catch (e: Exception) { repository.showError(e.message ?: "This lesson needs internet to load.") }
            finally { contentLoading = false }
        }
    }
    BackHandler(enabled = webUrl == null && (drawer.isOpen || history.size > 1)) {
        if (drawer.isOpen) scope.launch { drawer.close() }
        else { if (currentLesson?.type == LessonType.VIDEO) graph.playback.stop(); history.removeAt(history.lastIndex) }
    }

    if (webUrl != null) {
        val browser: @Composable () -> Unit = { AcademyWebScreen(
            url = webUrl!!, signingIn = signingIn,
            onClose = {
                if (signingIn) graph.applicationScope.launch {
                    resumeSignInDownloads(graph.courseDownloads::resumeAfterSignIn, repository::showError)
                }
                webUrl = null; signingIn = false
            },
            onSignedIn = { webUrl = null; signingIn = false; refresh(afterSignIn = true) },
        ) }
        if (signingIn) SignInPreparation(
            prepare = { graph.courseDownloads.pauseAll(forSignIn = true) },
            onError = { error ->
                webUrl = null; signingIn = false
                runAction { repository.showError(error.message ?: "Could not prepare sign-in. Try again.") }
            },
            content = browser,
        ) else browser()
        return
    }

    val menu: @Composable () -> Unit = {
        if (currentLesson != null) AcademyLessonTheme { CurriculumMenu(state, currentLesson,
            onDashboard = { navigate("dashboard") }, onLesson = ::openLesson,
            onExpanded = { ids -> runAction { repository.updateLocal { it.copy(expandedChapterIds = ids) } } },
        ) } else MainMenu(route, onNavigate = ::navigate, onWebsite = { openWebsite(it) })
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp && state.signedIn
        val body: @Composable () -> Unit = {
            Scaffold(
                topBar = {
                    AcademyTopBar(title = when {
                        currentLesson != null -> "Lesson & practice"
                        route == "dashboard" -> "Rachel’s English"
                        route == "account" -> "Settings & Help"
                        route == "offline" -> "Offline courses"
                        route.startsWith("downloads:") -> "Offline details"
                        route.startsWith("course:") -> "Course overview"
                        else -> route
                    }, navigationIcon = {
                        if (currentLesson != null) {
                            IconButton(onClick = { navigate("course:${currentLesson.courseId}") }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Course contents") }
                        } else if (state.signedIn && history.size > 1 && !currentLessonRoute(route)) {
                            IconButton(onClick = { history.removeAt(history.lastIndex) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                        } else if (!wide && state.signedIn) IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, if (currentLesson != null) "Open curriculum" else "Open menu") }
                    }, actions = {
                        if (currentLesson != null && !wide) IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, "Open curriculum") }
                        else if (state.signedIn) IconButton(onClick = { navigate("account") }) { Icon(Icons.Default.Settings, "Settings and Help") }
                    })
                }, snackbarHost = { SnackbarHost(snackbar) },
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
                    if (!state.initialised) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (startupFailure == null) { CircularProgressIndicator(); Text("Opening your library…") }
                            else {
                                Text("Could not open your saved library.", style = MaterialTheme.typography.titleMedium)
                                Text(startupFailure!!)
                                Button(onClick = { startupFailure = null; graph.initialiseLibrary() }) { Text("Retry opening library") }
                            }
                        }
                    } else if (!state.signedIn) {
                        SignInScreen(state.loading, importFailure, onSignIn = ::signIn, onRetry = { refresh() }, onSignOut = { signOut(false) })
                    } else {
                        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                            screenStates.SaveableStateProvider(route) {
                            Box(Modifier.widthIn(max = 920.dp).fillMaxSize()) {
                            val course = route.takeIf { it.startsWith("course:") }?.substringAfter(':')?.toLongOrNull()?.let(state::course)
                            when {
                                currentLesson != null -> {
                                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                                        if (contentLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                                        AcademyLessonTheme { LessonScreen(state, currentLesson, state.contents[currentLesson.id], repository, graph.playback,
                                            onOpenUrl = { openWebsite(it) },
                                            onContentLink = ::openContentLink,
                                            onBack = { navigate("course:${currentLesson.courseId}") },
                                            onComplete = {
                                                runAction {
                                                    repository.completeLesson(currentLesson.id)
                                                    if (history.lastOrNull() != "lesson:${currentLesson.id}" || webUrl != null) return@runAction
                                                    val lessons = state.course(currentLesson.courseId)?.orderedLessons().orEmpty()
                                                    val next = lessons.dropWhile { it.id != currentLesson.id }.drop(1).firstOrNull { it.accessible }
                                                    if (next != null) {
                                                        history[history.lastIndex] = "lesson:${next.id}"
                                                        repository.selectLesson(next.id)
                                                    } else navigate("course:${currentLesson.courseId}")
                                                }
                                            }) }
                                    }
                                }
                                course != null -> CourseScreen(state, course, onLesson = ::openLesson, onExpandedChange = { ids -> runAction { repository.updateLocal { it.copy(expandedChapterIds = ids) } } })
                                route == "offline" -> OfflineCoursesScreen(state,
                                    onSave = { runAction { graph.courseDownloads.saveCourse(it) } },
                                    onRemove = { runAction { graph.courseDownloads.removeCourse(it) } },
                                    onDetails = { navigate("downloads:$it") }, onOpenCourse = { navigate("course:$it") })
                                route.startsWith("downloads:") -> DownloadsScreen(state,
                                    onPause = { runAction { graph.courseDownloads.pause(it) } },
                                    onResume = { runAction { graph.courseDownloads.resume(it) } },
                                    onCancel = { runAction { graph.courseDownloads.cancel(it) } },
                                    onRemove = { runAction { graph.courseDownloads.remove(it) } },
                                    onOpenCourse = { navigate("course:$it") }, onBrowse = { navigate("All Courses") },
                                    onUseMobileData = { runAction { graph.courseDownloads.useMobileData(it) } }, onSignIn = ::signIn,
                                    onStorageSettings = ::storageSettings, onRedownloadAsset = { runAction { graph.courseDownloads.redownloadAsset(it) } },
                                    courseId = route.substringAfter(':').toLongOrNull())
                                route == "account" -> AccountScreen(state,
                                    onAutomaticDownloads = { value -> runAction { graph.courseDownloads.setAutomaticDownloads(value) } },
                                    onDownloadVideos = { value -> runAction { repository.updateLocal { it.copy(downloadVideos = value) }; graph.courseDownloads.prepareLibrary() } },
                                    onSaveAllEnrolledCourses = { value -> runAction { graph.courseDownloads.setSaveAllEnrolledCourses(value) } },
                                    onWifiOnly = { value -> runAction { repository.updateLocal { it.copy(wifiOnly = value) }; graph.courseDownloads.refreshConstraints() } },
                                    onStorageLimit = { value -> runAction { repository.updateLocal { it.copy(storageLimitBytes = value) }; graph.courseDownloads.resumeAfterStorageChange(); graph.courseDownloads.prepareLibrary() } },
                                    onSignIn = ::signIn,
                                    onSignOut = ::signOut, onWebsite = { openWebsite(it) }, onDownloads = { navigate("offline") })
                                else -> LibraryScreen(state, if (route == "dashboard") "My Dashboard" else route,
                                    onCourse = { navigate("course:${it.id}") }, onLesson = ::openLesson, onNavigate = ::navigate)
                            }
                            }
                            }
                        }
                        val playbackState by graph.playback.state.collectAsStateWithLifecycle()
                        if (playbackState.lessonId != currentLesson?.id) PlaybackMiniPlayer(graph.playback, onOpenLesson = { id -> state.lesson(id)?.let(::openLesson) })
                    }
                }
            }
        }
        if (wide) Row(Modifier.fillMaxSize()) {
            AcademyNavigationPane { menu() }
            Box(Modifier.weight(1f)) { body() }
        } else ModalNavigationDrawer(drawerState = drawer, drawerContent = { ModalDrawerSheet(Modifier.widthIn(max = 360.dp)) { menu() } }, gesturesEnabled = state.signedIn) { body() }
    }


}

@Composable internal fun SignInScreen(loading: Boolean, error: String?, onSignIn: () -> Unit, onRetry: () -> Unit, onSignOut: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 600.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 40.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        ScreenHeading("Your English.\nA little every day.", "Listen, repeat, and keep learning wherever you are.")
        Text("Sign in with your Rachel’s English Academy account. Your enrolled courses and supported lessons are saved for offline practice.")
        Button(onClick = onSignIn, enabled = !loading, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Sign in to Academy") }
        if (loading) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Importing your courses…") }
        if (error != null && !loading) {
            Text(error, color = MaterialTheme.colorScheme.error)
            Button(onClick = onRetry) { Text("Retry course import") }
            OutlinedButton(onClick = onSignOut) { Text("Sign out") }
        }
        Text("An Academy membership is required. Your password is entered only on the Academy’s own sign-in page.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Already downloaded lessons stay on this device and work without internet while you remain signed in.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    }
}

@Composable internal fun MainMenu(route: String, onNavigate: (String) -> Unit, onWebsite: (String) -> Unit) {
    Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Rachel’s English\nAcademy", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 20.dp))
        listOf("My Dashboard" to "dashboard", "Essentials" to "Essentials", "Daily Plan" to "Daily Plan", "All Courses" to "All Courses").forEach { (label, value) ->
            NavigationDrawerItem(label = { Text(label) }, selected = route == value, onClick = { onNavigate(value) })
        }
        NavigationDrawerItem(label = { Text("Offline courses") }, selected = route == "offline", onClick = { onNavigate("offline") })
        HorizontalDivider(Modifier.padding(vertical = 16.dp))
        NavigationDrawerItem(label = { Text("Community") }, badge = { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp)) }, selected = false, onClick = { onWebsite("https://community.rachelsenglish.com/home") })
        NavigationDrawerItem(label = { Text("Live Events") }, selected = false, onClick = { onWebsite("https://community.rachelsenglish.com/c/live-classes/?sort=asc") })
        NavigationDrawerItem(label = { Text("Settings & Help") }, selected = route == "account", onClick = { onNavigate("account") })
    }
}

@Composable internal fun CurriculumMenu(state: AppState, lesson: Lesson, onDashboard: () -> Unit, onLesson: (Lesson) -> Unit, onExpanded: (Set<Long>) -> Unit) {
    val course = state.course(lesson.courseId) ?: return
    var search by rememberSaveable(course.id) { mutableStateOf("") }
    var expanded by rememberSaveable(course.id) { mutableStateOf(state.local.expandedChapterIds + lesson.chapterId) }
    var beforeSearch by rememberSaveable(course.id) { mutableStateOf<Set<Long>?>(null) }
    LaunchedEffect(lesson.id) { expanded = expanded + lesson.chapterId }
    LaunchedEffect(search) {
        if (search.isNotBlank()) {
            if (beforeSearch == null) beforeSearch = expanded
            expanded = course.lessons.filter { it.title.contains(search, true) }.map { it.chapterId }.toSet()
        } else if (beforeSearch != null) { expanded = beforeSearch!!; beforeSearch = null }
    }
    Column(Modifier.fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 16.dp)) {
        TextButton(onClick = onDashboard, modifier = Modifier.heightIn(min = 48.dp)) { Text("Go to Dashboard") }
        Text(course.title, style = MaterialTheme.typography.titleLarge)
        val completed = course.lessons.count { state.isCompleted(it.id) }
        Text("$completed / ${course.lessons.size} complete · On this device", modifier = Modifier.padding(vertical = 8.dp))
        LinearProgressIndicator(progress = { if (course.lessons.isEmpty()) 0f else completed.toFloat()/course.lessons.size }, modifier = Modifier.fillMaxWidth())
        Box(Modifier.padding(vertical = 12.dp)) { StudySearchField(search, { search = it }, "Search by lesson title", "Clear lesson search") }
        LazyColumn {
            val chapters = course.chapters.ifEmpty { course.lessons.map { it.chapterId }.distinct().mapIndexed { index, id -> Chapter(id = id, title = "Lessons", position = index) } }
            chapters.sortedBy { it.position }.forEach { chapter ->
                val rows = course.orderedLessons().filter { it.chapterId == chapter.id && it.title.contains(search, true) }
                if (rows.isNotEmpty()) {
                    item(key = "chapter:${chapter.id}") {
                        Row(Modifier.fillMaxWidth().semantics { stateDescription = if (chapter.id in expanded) "Expanded" else "Collapsed" }.clickable { expanded = if (chapter.id in expanded) expanded - chapter.id else expanded + chapter.id; onExpanded(expanded) }.padding(vertical = 16.dp)) {
                            Text(chapter.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text("${rows.count { state.isCompleted(it.id) }}/${rows.size}", style = MaterialTheme.typography.bodySmall)
                            Icon(if (chapter.id in expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                        }
                    }
                    if (chapter.id in expanded) items(rows, key = { it.id }) { row ->
                        LessonRow(state, row, selected = row.id == lesson.id, onClick = { onLesson(row) })
                    }
                    item(key = "divider:${chapter.id}") { HorizontalDivider() }
                }
            }
            if (course.lessons.none { it.title.contains(search, true) }) item { Text("No lessons match “$search”.", Modifier.padding(12.dp)) }
        }
    }
}
