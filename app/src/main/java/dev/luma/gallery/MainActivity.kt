package dev.luma.gallery

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

import android.Manifest.permission.*
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.compose.*
import androidx.navigation.compose.*
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*

internal enum class MediaAccess(val canRead: Boolean) {
    NEEDS_MANAGEMENT(false), NEEDS_READ(false), LIMITED(true), FULL(true)
}

internal fun mediaAccess(managementAllowed: Boolean, grants: List<Boolean>) = when {
    !managementAllowed -> MediaAccess.NEEDS_MANAGEMENT
    grants.none { it } -> MediaAccess.NEEDS_READ
    // The optional third grant on Android 14+ covers only selected photos and videos.
    grants.take(2).all { it } -> MediaAccess.FULL
    else -> MediaAccess.LIMITED
}

internal fun Context.mediaManagementAllowed() =
    Build.VERSION.SDK_INT < 31 || MediaStore.canManageMedia(this)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val vm by viewModels<GalleryModel>()
    private val requests by viewModels<Requests>()
    private val permissions get() = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(READ_MEDIA_IMAGES,READ_MEDIA_VIDEO,READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT == 33 -> arrayOf(READ_MEDIA_IMAGES,READ_MEDIA_VIDEO)
        else -> arrayOf(READ_EXTERNAL_STORAGE)
    }
    private var access by mutableStateOf<MediaAccess?>(null)
    private fun updateAccess() {
        val grants = permissions.map { checkSelfPermission(it) == PERMISSION_GRANTED }
        val current = mediaAccess(mediaManagementAllowed(), grants)
        access = current
        vm.setMediaAccess(current.canRead)
    }
    override fun onResume() {
        super.onResume()
        updateAccess()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(android.R.style.Theme_Material_NoActionBar)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 31) {
            // The first Compose frame continues directly from the system launch mark.
            splashScreen.setOnExitAnimationListener { it.remove() }
        }
        setContent {
            var launching by remember { mutableStateOf(savedInstanceState == null) }
            val options by vm.options.collectAsStateWithLifecycle()
            val dark = options.theme == 2 || options.theme == 0 && isSystemInDarkTheme()
            val colors = if (dark) darkColorScheme(
                primary = Color(0xFF83BAFF), background = Color(0xFF101216), surface = Color(0xFF101216),
                surfaceContainer = Color(0xFF1B1E24), secondaryContainer = Color(0xFF203B60)
            ) else lightColorScheme(primary = Color(0xFF125BC0), background = Color(0xFFF8F9FD),
                surface = Color(0xFFF8F9FD), surfaceContainer = Color.White, secondaryContainer = Color(0xFFDCEAFF))
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { updateAccess() }
            MaterialTheme(colorScheme = colors) {
                SideEffect {
                    androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).apply {
                        isAppearanceLightStatusBars = !launching && !dark
                        isAppearanceLightNavigationBars = !launching && !dark
                    }
                }
                val allow = { permission.launch(permissions) }
                val settings = {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))
                }
                when (val current = access) {
                    null -> Unit
                    MediaAccess.NEEDS_MANAGEMENT -> MediaManagementPrompt()
                    MediaAccess.NEEDS_READ -> Surface(Modifier.fillMaxSize()) {
                        Box(Modifier.safeDrawingPadding()) {
                            Notice(Icons.Rounded.AddPhotoAlternate, "Allow photos and videos",
                                "Choose which photos and videos Luma can display on this device.") {
                                Button(onClick = allow) { Text("Choose media access") }
                                TextButton(onClick = settings) { Text("Open app settings") }
                            }
                        }
                    }
                    MediaAccess.LIMITED, MediaAccess.FULL -> {
                        SystemActions(vm, requests)
                        Gallery(vm, requests, options, current == MediaAccess.LIMITED, allow, settings)
                    }
                }
                if (launching) LumaSplash { launching = false }
            }
        }
    }
}

@Composable
private fun MediaManagementPrompt() {
    val context = LocalContext.current
    var unavailable by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding()) {
            Notice(Icons.Rounded.PhotoLibrary, "Allow Luma to manage media?",
                "Luma requires this access to open your gallery. It lets Luma move, restore and delete photos and videos without a second Android prompt. Luma will still ask before deleting.") {
                Button(onClick = {
                    if (Build.VERSION.SDK_INT >= 31) {
                        val intent = Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA,
                            Uri.fromParts("package", context.packageName, null))
                        try {
                            context.startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                            unavailable = true
                        } catch (_: SecurityException) {
                            unavailable = true
                        }
                    }
                }) { Text("Allow app to manage media") }
                if (unavailable) Text("In Android Settings, open Special app access → Media management apps and enable Luma.",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
fun IconAction(icon: ImageVector, label: String, click: () -> Unit) {
    IconButton(onClick = click) { Icon(icon,label) }
}

@Composable
fun Notice(icon: ImageVector, title: String, body: String = "", content: @Composable ColumnScope.() -> Unit = {}) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon,null,Modifier.size(54.dp),tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(18.dp))
        Text(title,style = MaterialTheme.typography.titleLarge,fontWeight = FontWeight.Bold)
        if (body.isNotBlank()) Text(body,Modifier.padding(vertical = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        content()
    }
}

private val tabs = listOf("Photos" to Icons.Rounded.PhotoLibrary,"Albums" to Icons.Rounded.CollectionsBookmark,
    "Tools" to Icons.Rounded.Widgets)

@Composable
fun Gallery(vm: GalleryModel, requests: Requests, options: Options, limited: Boolean,
            allow: ()->Unit, settings: ()->Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val lib by vm.library.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { for (message in vm.messages) snackbar.showSnackbar(message) }
    var filter by rememberSaveable { mutableStateOf("Photos") }
    var query by rememberSaveable { mutableStateOf("") }
    var focus by rememberSaveable { mutableStateOf("") }
    var timeline by remember { mutableStateOf<Timeline?>(null) }
    var status by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val vault: (List<Media>)->Unit = { items ->
        VaultActivity.open(context,VaultInput(items,lib.legacyHidden))
        if (route == "Viewer") nav.popBackStack()
    }
    val open: (String)->Unit = {
        if (it == "Private vault") vault(emptyList())
        else if (it == "Color picker" || it == "Collage maker" || BatchTool.entries.any { tool -> tool.title == it }) nav.navigate(it)
        else {
            query = ""
            filter = it
            timeline = null
            nav.navigate("Collection")
        }
    }
    val back: ()->Unit = { nav.popBackStack() }
    val show: (Media,Boolean)->Unit = { media, play ->
        focus = media.key
        nav.navigate(if (play) "Player" else "Viewer")
    }
    LaunchedEffect(route) {
        if (route == "Photos" && filter != "Photos") {
            timeline = null
            filter = "Photos"
            query = ""
        }
    }
    val needsMedia = route in listOf("Photos","Collection","Viewer","Player","Editor")
    LaunchedEffect(lib,filter,query,needsMedia,limited) {
        if (!needsMedia || lib.loading) {
            timeline = null
            return@LaunchedEffect
        }
        failed = false
        status = ""
        try {
            if (filter == "Search") delay(180)
            timeline = vm.timeline(lib,filter,query) { status = it }
        } catch (e: Exception) {
            ensureActive()
            timeline = null
            status = e.localizedMessage ?: "Unable to read media"
            failed = true
        }
    }
    Scaffold(contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (tabs.any { it.first == route }) NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                tabs.forEach { (title,icon) ->
                    NavigationBarItem(selected = title == route, icon = { Icon(icon,null) },label = { Text(title) },
                        onClick = {
                            if (route != title) nav.navigate(title) {
                                popUpTo("Photos")
                                launchSingleTop = true
                            }
                        })
                }
            }
        }) { padding ->
        val edgeToEdge = route == "Player" || route == "Viewer"
        NavHost(nav,"Photos",Modifier.fillMaxSize().padding(if (edgeToEdge) PaddingValues() else padding)) {
            for (screen in listOf("Photos","Collection","Albums","Tools","Settings")) composable(screen) {
                val root = screen in tabs.map { it.first }
                val title = when {
                    screen != "Collection" -> screen
                    filter.startsWith("album/") -> lib.albums.find { it.id.toString() == filter.substringAfter('/') }?.name ?: "Album"
                    filter.startsWith("folder/") -> filter.removePrefix("folder/").trimEnd('/').substringAfterLast('/')
                    else -> filter
                }
                Column {
                    Row(Modifier.fillMaxWidth().padding(start = if (root) 18.dp else 2.dp,end = 6.dp).height(66.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (!root) IconAction(Icons.AutoMirrored.Rounded.ArrowBack,"Back",back)
                        Text(title,Modifier.weight(1f), fontSize = if (root) 30.sp else 23.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (root) {
                            IconAction(Icons.Rounded.Search,"Search") { open("Search") }
                            IconAction(Icons.Rounded.Settings,"Settings") { nav.navigate("Settings") }
                        }
                        if (screen == "Collection" && filter == "Trash" && lib.trash.isNotEmpty())
                            TextButton(onClick = { requests.ask(Operation.ERASE,lib.trash) }) { Text("Empty trash") }
                    }
                    if (limited && root) TextButton(onClick = allow) { Text("Limited access  ·  Manage selection") }
                    when {
                        screen == "Settings" -> SettingsPanel(vm,options,open,settings,allow)
                        screen == "Tools" -> Tools(lib,options,open)
                        lib.error != null -> Notice(Icons.Rounded.ErrorOutline,"Cannot load library",lib.error.orEmpty()) {
                            Button(onClick = { vm.refresh() }) { Text("Retry") }
                        }
                        screen == "Albums" -> Albums(vm,lib,open)
                        else -> {
                            if (screen == "Collection" && filter == "Search") OutlinedTextField(query,{ query = it },
                                Modifier.fillMaxWidth().padding(14.dp),singleLine = true,
                                placeholder = { Text("File, folder or YYYY-MM-DD") },shape = RoundedCornerShape(18.dp))
                            val feed = timeline
                            if (feed == null) Notice(Icons.Rounded.PhotoLibrary,if (failed) "Scan interrupted" else "Loading library",status) {
                                if (!failed) CircularProgressIndicator()
                            } else key(filter) { Grid(feed,filter,vm,requests,lib,options,show,vault) }
                        }
                    }
                }
            }
            composable("Color picker") { ColorPicker(back) }
            composable("Collage maker") { CollageMaker(vm,back) }
            for (tool in BatchTool.entries) composable(tool.title) { BatchImageScreen(tool,vm,back) }
            composable("Viewer") {
                val list = timeline?.items
                if (list?.isEmpty() == true || failed) LaunchedEffect(Unit) { back() }
                else if (list != null) Viewer(list,focus,{ focus = it },lib,vm,requests,options,back,vault) { nav.navigate(it) }
            }
            for (destination in listOf("Player","Editor")) composable(destination) {
                val media = lib.media.find { it.key == focus }
                if (media == null) {
                    if (!lib.loading) LaunchedEffect(Unit) { back() }
                } else if (destination == "Player") {
                    val videos = remember(timeline) { timeline?.items.orEmpty().filter { it.video && !it.trashed } }
                    Player(media,videos,back)
                }
                else Editor(media,vm,back)
            }
        }
    }
}
