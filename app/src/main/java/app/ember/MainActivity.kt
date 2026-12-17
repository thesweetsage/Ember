package app.ember

import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import app.ember.ui.CostScreen
import app.ember.ui.LockScreen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.ember.data.Store
import app.ember.ui.ArchivesScreen
import app.ember.ui.BottomNav
import app.ember.ui.BuilderScreen
import app.ember.ui.EmberBottomBar
import app.ember.ui.IdeasScreen
import app.ember.ui.Section
import app.ember.ui.ChatScreen
import app.ember.ui.ChatSettingsScreen
import app.ember.ui.ChatsScreen
import app.ember.ui.EditCharacterScreen
import app.ember.ui.EmberColors
import app.ember.ui.EmberTheme
import app.ember.ui.LibraryScreen
import app.ember.ui.MemoryScreen
import app.ember.ui.PersonasScreen
import app.ember.ui.RulesScreen
import app.ember.ui.SearchScreen
import app.ember.ui.SettingsScreen

class MainActivity : FragmentActivity() {
    companion object {
        const val EXTRA_CHAT = "openChat"
        const val EXTRA_STORY = "openStory"
    }

    /** Shown over the app until you unlock, when the fingerprint lock is on. */
    private var locked by mutableStateOf(false)
    private var leftAt = 0L
    /** A chat to open, from tapping a "reply is ready" notification. */
    private var openChatId by mutableStateOf<String?>(null)
    private var openStoryId by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_CHAT)?.let { openChatId = it }
        intent.getStringExtra(EXTRA_STORY)?.let { openStoryId = it }
    }

    override fun onStop() {
        super.onStop()
        leftAt = System.currentTimeMillis()
        app.ember.work.Generation.appVisible = false
        // Leaving Ember: save to the Drive sync file if anything changed.
        if (app.ember.data.DriveSync.on) syncScope.launch { app.ember.data.DriveSync.push(applicationContext) }
    }

    private val syncScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    override fun onStart() {
        super.onStart()
        app.ember.work.Generation.appVisible = true
        // Lock again after being away for more than 30 seconds (not for quick trips to the photo picker).
        if (Store.settings.lockEnabled && leftAt > 0 && System.currentTimeMillis() - leftAt > 30_000) locked = true
        // Opening Ember: load the Drive copy if the other device saved something newer, then reopen fresh.
        if (app.ember.data.DriveSync.on) syncScope.launch {
            if (app.ember.data.DriveSync.pull(applicationContext)) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { restartAfterSync() }
        }
    }

    fun restartAfterSync() {
        Store.reload()
        startActivity(
            android.content.Intent(this, MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("synced", true)
        )
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.init(applicationContext)
        app.ember.work.Generation.init(applicationContext)
        locked = Store.settings.lockEnabled && intent?.getBooleanExtra("synced", false) != true
        openChatId = intent?.getStringExtra(EXTRA_CHAT)
        openStoryId = intent?.getStringExtra(EXTRA_STORY)
        app.ember.work.StoryWorker.schedule(applicationContext)
        // So Ember can tell you when a reply is ready while you're away.
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        setContent {
            EmberTheme {
              // Tablet: text and buttons a bit bigger, easier to read from the walking pad.
              val d = androidx.compose.ui.platform.LocalDensity.current
              val tablet = androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp >= 600
              androidx.compose.runtime.CompositionLocalProvider(
                  androidx.compose.ui.platform.LocalDensity provides if (tablet) androidx.compose.ui.unit.Density(d.density * 1.12f, d.fontScale * 1.08f) else d,
              ) {
                // Tablet / DeX (PC mode): keep the whole app clear of the taskbar, status bar and keyboard,
                // so nothing (like the reply box) sits behind the bar at the bottom.
                Box(
                    Modifier.fillMaxSize().background(EmberColors.Bg)
                        .then(if (tablet) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier)
                ) {
                    val nav = rememberNavController()
                    val idArg = listOf(navArgument("id") { type = NavType.StringType })
                    fun tab(route: String) = nav.navigate(route) { popUpTo("library"); launchSingleTop = true }
                    val bottom = BottomNav(
                        characters = { nav.popBackStack("library", inclusive = false) },
                        chats = { tab("chats") },
                        ideas = { tab("ideas") },
                        personas = { tab("personas") },
                        createManual = { Store.editorDraft = null; nav.navigate("edit/new") },
                        createWithAi = { nav.navigate("builder") },
                        continueBuild = { nav.navigate("builder/$it") },
                        polish = { nav.navigate("polish") },
                    )
                    androidx.compose.runtime.LaunchedEffect(openChatId) {
                        openChatId?.let { id -> if (Store.character(id) != null) nav.navigate("chat/$id") { launchSingleTop = true }; openChatId = null }
                    }
                    androidx.compose.runtime.LaunchedEffect(openStoryId) {
                        openStoryId?.let { id -> if (Store.story(id) != null) nav.navigate("story/$id") { launchSingleTop = true }; openStoryId = null }
                    }
                    NavHost(navController = nav, startDestination = "library") {
                        composable("library") {
                            LibraryScreen(
                                openChat = { nav.navigate("chat/$it") },
                                editCharacter = { nav.navigate("edit/$it") },
                                openRules = { nav.navigate("rules") },
                                openSettings = { nav.navigate("settings") },
                                bottomBar = { EmberBottomBar(Section.Characters, bottom) },
                                openWrapped = { nav.navigate("wrapped") },
                            )
                        }
                        composable("chats") {
                            ChatsScreen(
                                openChat = { nav.navigate("chat/$it") },
                                bottomBar = { EmberBottomBar(Section.Chats, bottom) },
                                openStory = { nav.navigate("story/$it") },
                            )
                        }
                        composable("story/{id}") { e ->
                            app.ember.ui.StoryScreen(e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
                        }
                        composable("ideas") {
                            IdeasScreen(
                                buildFrom = { idea -> Store.builderSeed = idea; nav.navigate("builder") },
                                bottomBar = { EmberBottomBar(Section.Ideas, bottom) },
                                openChat = { nav.navigate("chat/$it") },
                            )
                        }
                        composable("builder") {
                            BuilderScreen(null, onBack = { nav.popBackStack() }, openEditor = { nav.navigate("edit/new") })
                        }
                        composable("builder/{id}", arguments = idArg) { entry ->
                            BuilderScreen(entry.arguments?.getString("id"), onBack = { nav.popBackStack() }, openEditor = { nav.navigate("edit/new") })
                        }
                        composable("edit/{id}", arguments = idArg) { entry ->
                            val id = entry.arguments?.getString("id") ?: "new"
                            EditCharacterScreen(
                                characterId = id,
                                onBack = { nav.popBackStack() },
                                onCreated = { newId ->
                                    nav.popBackStack()
                                    nav.navigate("chat/$newId")
                                },
                            )
                        }
                        composable("chat/{id}", arguments = idArg) { entry ->
                            val id = entry.arguments?.getString("id") ?: ""
                            ChatScreen(
                                characterId = id,
                                onBack = { nav.popBackStack() },
                                editCharacter = { nav.navigate("edit/$id") },
                                openRules = { nav.navigate("rules") },
                                openChatSettings = { nav.navigate("chatsettings/$id") },
                                openMemory = { nav.navigate("memory/$id") },
                                openArchives = { nav.navigate("archives/$id") },
                                openSearch = { nav.navigate("search/$id") },
                                openPersonas = { nav.navigate("personas") },
                                openNewDraft = { nav.navigate("edit/new") },
                            )
                        }
                        composable("chatsettings/{id}", arguments = idArg) { entry ->
                            val id = entry.arguments?.getString("id") ?: ""
                            ChatSettingsScreen(
                                characterId = id,
                                onBack = { nav.popBackStack() },
                                openMemory = { nav.navigate("memory/$id") },
                                openArchives = { nav.navigate("archives/$id") },
                                openSearch = { nav.navigate("search/$id") },
                                openRules = { nav.navigate("rules") },
                                openSettings = { nav.navigate("settings") },
                                openCosts = { nav.navigate("costs") },
                            )
                        }
                        composable("memory/{id}", arguments = idArg) { entry ->
                            MemoryScreen(entry.arguments?.getString("id") ?: "", onBack = { nav.popBackStack() })
                        }
                        composable("archives/{id}", arguments = idArg) { entry ->
                            val id = entry.arguments?.getString("id") ?: ""
                            ArchivesScreen(id, onBack = { nav.popBackStack("chat/$id", inclusive = false) || nav.popBackStack() })
                        }
                        composable("search/{id}", arguments = idArg) { entry ->
                            val id = entry.arguments?.getString("id") ?: ""
                            SearchScreen(id, onBack = { nav.popBackStack("chat/$id", inclusive = false) || nav.popBackStack() })
                        }
                        composable("personas") {
                            PersonasScreen(onBack = { nav.popBackStack() }, bottomBar = { EmberBottomBar(Section.Personas, bottom) })
                        }
                        composable("polish") { app.ember.ui.PolishScreen(onBack = { nav.popBackStack() }) }
                        composable("rules") { RulesScreen(onBack = { nav.popBackStack() }) }
                        composable("settings") {
                            SettingsScreen(onBack = { nav.popBackStack() }, openPersonas = { nav.navigate("personas") }, openCosts = { nav.navigate("costs") }, openTrash = { nav.navigate("trash") })
                        }
                        composable("trash") { app.ember.ui.TrashScreen(onBack = { nav.popBackStack() }) }
                        composable("wrapped") { app.ember.ui.WrappedScreen(onBack = { nav.popBackStack() }) }
                        composable("costs") { CostScreen(onBack = { nav.popBackStack() }) }
                    }
                    if (locked) LockScreen(this@MainActivity) { locked = false }
                }
              }
            }
        }
    }
}
