package dev.rustdroid.ide.ui.home

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.rememberLauncherForActivityResult
import dev.rustdroid.ide.R
import androidx.compose.ui.res.stringResource
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit

import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.MoreVert
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.rustdroid.ide.di.AppContainer
import dev.rustdroid.ide.model.ProjectSummary
import dev.rustdroid.ide.projects.RsImport
import dev.rustdroid.ide.ui.components.ConfirmDialog
import dev.rustdroid.ide.ui.components.EmptyState
import dev.rustdroid.ide.ui.components.RdIcons
import dev.rustdroid.ide.ui.components.ferrdroidActivity
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import dev.rustdroid.ide.projects.ProjectTemplate
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    onOpenProject: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTerminal: (String) -> Unit,
    /** R4A: abrir el proyecto con el chat de la IA ya abierto. */
    onOpenProjectChat: (String) -> Unit = onOpenProject,
) {
    val aiActivity by container.chatStore.activity.collectAsStateWithLifecycle()
    // R4A: con la IA apagada (Opciones) no hay chat ni botones AI en Inicio
    val aiOn by dev.rustdroid.ide.util.AppSettings.aiEnabled.collectAsStateWithLifecycle()
    val vm: HomeViewModel = viewModel(factory = HomeViewModel.factory(container))
    val projects by vm.projects.collectAsStateWithLifecycle()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val creating by vm.creating.collectAsStateWithLifecycle()
    val createLog by vm.createLog.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()

    var showNewDialog by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ProjectSummary?>(null) }
    var renameTarget by remember { mutableStateOf<ProjectSummary?>(null) }
    var folderCandidate by remember { mutableStateOf<File?>(null) }
    var adopting by remember { mutableStateOf(false) }
    var showFolderPicker by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refresh() }

    // R4A: copia de seguridad de un proyecto (.zip) y restaurarla
    val backup = rememberProjectBackup()
    val restore = rememberProjectRestore(
        container,
        onRestored = { ref -> showNewDialog = false; vm.refresh(); onOpenProject(ref) },
        onError = { vm.reportError(it) },
    )

    // ---- R4A: Ferrdroid, la mascota ----
    val ferrdroidOn by dev.rustdroid.ide.util.AppSettings.ferrdroidVisible.collectAsStateWithLifecycle()
    val ferrdroid = dev.rustdroid.ide.ui.components.rememberFerrdroidState()
    val res = androidx.compose.ui.platform.LocalContext.current.resources
    val tips = remember { res.getStringArray(R.array.ferrdroid_tips).toList() }
    val wakeLines = remember { res.getStringArray(R.array.ferrdroid_wake).toList() }
    val createdMsg = stringResource(R.string.ferrdroid_created)

    // ---- R4A: tour de Ferrdroid (primera vez, u Opciones → Ver presentación) ----
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val tourSeen by dev.rustdroid.ide.util.AppSettings.tourSeen.collectAsStateWithLifecycle()
    var tourOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(tourSeen) {
        if (!tourSeen && !tourOpen) {
            kotlinx.coroutines.delay(400)
            tourOpen = true
        }
    }
    if (tourOpen) {
        dev.rustdroid.ide.ui.components.FerrdroidTourScreen(
            wakeLines = wakeLines,
            onClose = {
                tourOpen = false
                FerrdroidGreeting.done = true
                dev.rustdroid.ide.util.AppSettings.setTourSeen(appContext, true)
                ferrdroid.onActivity() // se durmió mientras durabas el tour: lo despierta
                ferrdroid.cheer(2000)
                if (projects.isEmpty()) ferrdroid.say(res.getString(R.string.ferrdroid_empty))
            },
        )
    }

    // ---- R4A (alcance de archivos): modo seguro y la pregunta de una vez ----
    val phoneAccess by dev.rustdroid.ide.util.AppSettings.phoneAccess.collectAsStateWithLifecycle()
    var safeQuestion by remember { mutableStateOf<List<String>?>(null) }
    var safeBusy by remember { mutableStateOf(false) }
    var safeResult by remember { mutableStateOf<PhoneAccess.GoSafeResult?>(null) }
    var folderBlocked by remember { mutableStateOf(false) }
    var unreachableTarget by remember { mutableStateOf<ProjectSummary?>(null) }
    val safeScope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (dev.rustdroid.ide.util.AppSettings.phoneAccessDecided(appContext)) return@LaunchedEffect
        if (PhoneAccess.hasStoragePermission(appContext)) {
            // ya tenía el permiso (instalación de antes): se pregunta una vez
            safeQuestion = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                PhoneAccess.readableExternal(container).map { it.name }
            }
        } else {
            dev.rustdroid.ide.util.AppSettings.setPhoneAccess(appContext, false)
        }
    }
    safeQuestion?.let { names ->
        if (!tourOpen) SafeModeQuestionDialog(
            externalNames = names,
            onSafe = {
                safeQuestion = null
                safeBusy = true
                safeScope.launch {
                    safeResult = PhoneAccess.goSafe(container, copy = true)
                    safeBusy = false
                    vm.refresh()
                }
            },
            onKeepAccess = {
                safeQuestion = null
                dev.rustdroid.ide.util.AppSettings.setPhoneAccess(appContext, true)
            },
        )
    }
    // modo seguro: "abrir carpeta" importa una COPIA con el selector de Android (sin permiso)
    val importTreePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            safeBusy = true
            vm.importTree(uri) { ref, err ->
                safeBusy = false
                if (ref != null) onOpenProject(ref) else vm.reportError(err ?: "")
            }
        }
    }
    // Android 13+: el selector de Android no lista nada en algunos celulares
    // (probado: moto g54, Android 15). Se presta el permiso un momento, se elige
    // en el selector propio de R4A, se copia y R4A lo devuelve al cerrarse.
    var showImportPicker by remember { mutableStateOf(false) }
    val importDeniedMsg = stringResource(R.string.home_storage_required)
    fun importDone(copied: Int) {
        val automatic = if (PhoneAccess.hasStoragePermission(appContext)) PhoneAccess.revokeStorage(appContext) else null
        if (automatic != null || copied > 0) {
            safeResult = PhoneAccess.GoSafeResult.Done(PhoneAccess.CopyResult(copied, emptyList()), automatic)
        }
    }
    val importPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) showImportPicker = true else vm.reportError(importDeniedMsg)
    }
    val startImport = {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            if (PhoneAccess.hasStoragePermission(appContext)) showImportPicker = true
            else importPermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            runCatching { importTreePicker.launch(null) }.onFailure { vm.reportError(it.message ?: "") }
        }
    }
    if (showImportPicker) {
        FolderPickerDialog(
            root = vm.storageRoot,
            onPick = { dir ->
                showImportPicker = false
                safeBusy = true
                vm.importFolderCopy(dir) { ref, err ->
                    safeBusy = false
                    if (ref == null) vm.reportError(err ?: "")
                    importDone(if (ref != null) 1 else 0)
                }
            },
            onDismiss = { showImportPicker = false; importDone(0) },
        )
    }
    if (safeBusy) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {},
            text = { Text(stringResource(R.string.phone_access_copying)) },
            confirmButton = {},
        )
    }
    safeResult?.let { SafeModeResultDialog(it) { safeResult = null } }
    if (folderBlocked) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { folderBlocked = false },
            title = { Text(stringResource(R.string.phone_access_folder_blocked_title)) },
            text = { Text(stringResource(R.string.phone_access_folder_blocked_text)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    folderBlocked = false
                    startImport()
                }) {
                    Text(stringResource(R.string.phone_access_import_copy))
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { folderBlocked = false; onOpenSettings() }) {
                    Text(stringResource(R.string.phone_access_go_settings))
                }
            },
        )
    }

    androidx.compose.runtime.LaunchedEffect(loaded) {
        // saluda una vez por sesión de la app; sin proyectos, explica cómo empezar
        if (!loaded) return@LaunchedEffect // todavía no se sabe si hay proyectos
        kotlinx.coroutines.delay(400)
        if (!dev.rustdroid.ide.util.AppSettings.tourSeen.value || tourOpen) {
            // el tour habla primero
        } else if (projects.isEmpty()) {
            ferrdroid.say(res.getString(R.string.ferrdroid_empty))
        } else if (!FerrdroidGreeting.done) {
            val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            ferrdroid.say(
                res.getString(
                    when (hour) {
                        in 6..12 -> R.string.ferrdroid_morning
                        in 13..19 -> R.string.ferrdroid_afternoon
                        else -> R.string.ferrdroid_night
                    },
                ),
            )
        }
        FerrdroidGreeting.done = true
    }
    val ferrdroidHeader: @Composable () -> Unit = {
        if (ferrdroidOn) {
            dev.rustdroid.ide.ui.components.Ferrdroid(
                state = ferrdroid,
                tips = tips,
                wakeLines = wakeLines,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
    }

    // ---- open folder in place ----
    // Permission first (legacy storage model at targetSdk 28 — see
    // build.gradle.kts), then R4A's own folder picker (FolderPickerDialog):
    // the system one refused ordinary folders on some phones.
    val storageRequiredMsg = stringResource(R.string.home_storage_required)
    val genericFailedMsg = stringResource(R.string.common_failed)
    val storagePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showFolderPicker = true
        } else {
            vm.reportError(
                storageRequiredMsg,
            )
        }
    }
    // R4A: R4A's own folder picker (the system one refuses some folders
    // "to protect your privacy"); the system picker stays as a fallback
    val openFolderPicker = {
        // R4A (alcance de archivos): en modo seguro R4A no pide el permiso
        if (!phoneAccess) folderBlocked = true
        else when (val perm = vm.storagePermissionToRequest()) {
            null -> showFolderPicker = true
            else -> storagePermission.launch(perm)
        }
    }
    if (showFolderPicker) {
        FolderPickerDialog(
            root = vm.storageRoot,
            onPick = { dir ->
                showFolderPicker = false
                vm.useFolder(dir, onReady = { folderCandidate = it }, onError = { vm.reportError(it) })
            },
            onDismiss = { showFolderPicker = false },
        )
    }

    // R4A: chat de Inicio (crear proyectos con la IA), en un cajón desde la derecha
    // el chat de Inicio está siempre: la casilla "Chat IA" del editor solo esconde el del editor
    // R4A: las charlas se leen del disco en segundo plano (antes trababan el arranque)
    val homeChats by androidx.compose.runtime.produceState(container.chatStore.homeIfLoaded) {
        if (value != null) return@produceState
        // al abrir la app, después de que Inicio esté listo (no le compite a la pantalla de carga)
        dev.rustdroid.ide.ui.components.StartupProgress.done.first {
            it.size == dev.rustdroid.ide.ui.components.StartupProgress.Step.entries.size
        }
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            container.chatStore.home
        }
    }
    val homeTools = remember { dev.rustdroid.ide.ai.HomeTools(container.projectRepository) }
    androidx.compose.runtime.DisposableEffect(homeChats) {
        val chats = homeChats ?: return@DisposableEffect onDispose { }
        chats.attach(homeTools)
        chats.markVisitStart()
        onDispose { chats.detach(homeTools) }
    }
    val chatDrawerState = dev.rustdroid.ide.ui.components.rememberEdgeDrawerState()
    val chatScope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.activity.compose.BackHandler(enabled = chatDrawerState.isOpen) {
        chatScope.launch { chatDrawerState.close() }
    }
    dev.rustdroid.ide.ui.components.EdgeDrawer(
        state = chatDrawerState,
        fromEnd = true,
        widthFraction = 0.9f,
        maxSheetWidth = 460.dp,
        edgeEnabled = aiOn,
        drawerContent = {
            if (!aiOn) return@EdgeDrawer
            val homeChats = homeChats ?: return@EdgeDrawer
            dev.rustdroid.ide.ui.chat.ChatDrawerSheet(
                chat = homeChats,
                onClose = { chatScope.launch { chatDrawerState.close() } },
                onOpenFile = { _, _ -> },
                onOpenProject = { ref ->
                    // la charla sigue en el proyecto nuevo
                    val dir = container.projectRepository.resolve(ref)
                    container.chatStore.copyTo(homeChats.current.value, dir, dir.name)
                    homeChats.newChat() // Inicio queda listo para el próximo proyecto
                    chatScope.launch { chatDrawerState.close() }
                    vm.refresh()
                    onOpenProject(ref)
                },
                home = true,
            )
        },
    ) {
    Scaffold(
        modifier = Modifier.ferrdroidActivity(ferrdroid),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "R4A",
                        color = MaterialTheme.colorScheme.primary,
                        // R4A: el título con Newsreader
                        fontFamily = dev.rustdroid.ide.ui.theme.NewsreaderFamily,
                        fontSize = androidx.compose.ui.unit.TextUnit(30f, androidx.compose.ui.unit.TextUnitType.Sp),
                    )
                },
                actions = {
                    // v0.2: the terminal moved OUT of the Home toolbar and
                    // ONTO each project card (plus the editor toolbar) — it
                    // is a per-project tool, not a global menu entry.
                    if (aiOn) IconButton(onClick = { chatScope.launch { chatDrawerState.open() } }) {
                        dev.rustdroid.ide.ui.chat.AiBadge(contentDescription = stringResource(R.string.ai_chat_open))
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.common_settings))
                    }
                },
            )
        },
        floatingActionButton = {
            if (!creating) Row(verticalAlignment = Alignment.CenterVertically) {
                // R4A: abrir carpeta, abajo junto a Nuevo proyecto
                androidx.compose.material3.SmallFloatingActionButton(
                    onClick = openFolderPicker,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Icon(RdIcons.FolderOpen, contentDescription = stringResource(R.string.home_open_folder_cd))
                }
                Spacer(Modifier.width(12.dp))
                ExtendedFloatingActionButton(
                    onClick = { showNewDialog = true },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.home_new_project)) },
                    // R4A: el verde de la marca vive acá (en Personalizado, el color principal)
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
        },
    ) { padding ->
        if (projects.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(padding)) {
            Box(Modifier.padding(horizontal = 16.dp)) { ferrdroidHeader() }
            // R4A: mientras se lee la lista no mostrar "no hay proyectos" (parpadeaba)
            if (loaded) Box(Modifier.fillMaxWidth().weight(1f)) {
                Column(
                    Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    EmptyState(
                        icon = RdIcons.Folder,
                        title = stringResource(R.string.home_empty_title),
                        subtitle = stringResource(R.string.home_empty_subtitle),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = openFolderPicker) {
                        Icon(RdIcons.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.home_open_folder))
                    }
                }
            }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "ferrdroid") { ferrdroidHeader() }
                items(projects, key = { it.dir.absolutePath }) { project ->
                    ProjectCard(
                        project = project,
                        onClick = {
                            if (project.unreachable) unreachableTarget = project
                            else onOpenProject(container.projectRepository.refOf(project.dir))
                        },
                        onOpenTerminal = {
                            onOpenTerminal(container.projectRepository.refOf(project.dir))
                        },
                        onDelete = { deleteTarget = project },
                        onRename = { if (!project.external) renameTarget = project },
                        onBackup = { backup(project.dir, project.name) },
                        onOpenChat = {
                            if (project.unreachable) unreachableTarget = project
                            else onOpenProjectChat(container.projectRepository.refOf(project.dir))
                        },
                        ai = if (aiOn) aiActivity[container.chatStore.keyOf(project.dir)] else null,
                        showAi = aiOn,
                    )
                }
            }
        }
    }
    } // chat de Inicio

    if (showNewDialog) {
        NewProjectDialog(
            busy = creating,
            log = createLog,
            onCreate = { name, template ->
                vm.create(name, template) { ok ->
                    if (ok) {
                        showNewDialog = false
                        ferrdroid.cheer(2500)
                        ferrdroid.say(createdMsg)
                    }
                }
            },
            onDismiss = { if (!creating) showNewDialog = false },
            onRestore = restore,
        )
    }

    // R4A (alcance de archivos): proyecto de afuera que R4A no puede leer
    unreachableTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { unreachableTarget = null },
            title = { Text(target.name) },
            text = {
                Text(
                    stringResource(
                        if (phoneAccess) R.string.home_unreachable_missing else R.string.home_unreachable_safe,
                        target.dir.path,
                    ),
                )
            },
            confirmButton = {
                if (!phoneAccess) {
                    TextButton(onClick = { unreachableTarget = null; onOpenSettings() }) {
                        Text(stringResource(R.string.phone_access_go_settings))
                    }
                } else {
                    TextButton(onClick = { unreachableTarget = null }) { Text(stringResource(R.string.common_dismiss)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.removeExternal(target); unreachableTarget = null }) {
                    Text(stringResource(R.string.home_unreachable_remove))
                }
            },
        )
    }

    deleteTarget?.let { target ->
        if (target.external) {
            // external folders belong to the user — removing the entry must
            // never delete the underlying files
            ConfirmDialog(
                title = stringResource(R.string.home_remove_title, target.name),
                text = stringResource(R.string.home_remove_body),
                confirmLabel = stringResource(R.string.common_remove),
                onConfirm = { vm.removeExternal(target); deleteTarget = null },
                onDismiss = { deleteTarget = null },
            )
        } else {
            ConfirmDialog(
                title = stringResource(R.string.home_delete_title, target.name),
                text = stringResource(R.string.home_delete_body),
                confirmLabel = stringResource(R.string.common_delete),
                onConfirm = { vm.delete(target); deleteTarget = null },
                onDismiss = { deleteTarget = null },
            )
        }
    }

    renameTarget?.let { target ->
        RenameDialog(
            initial = target.name,
            onRename = { newName ->
                vm.rename(target, newName)
                renameTarget = null
            },
            onDismiss = { renameTarget = null },
        )
    }

    folderCandidate?.let { dir ->
        AdoptFolderDialog(
            dir = dir,
            busy = adopting,
            onAdopt = { withCargo, packageName ->
                adopting = true
                vm.adoptFolder(dir, withCargo, packageName) { ref, err ->
                    adopting = false
                    folderCandidate = null
                    if (ref != null) onOpenProject(ref) else vm.reportError(err ?: genericFailedMsg)
                }
            },
            onDismiss = { if (!adopting) folderCandidate = null },
        )
    }

    error?.let { msg ->
        AlertDialog(
            onDismissRequest = { vm.clearError() },
            title = { Text(stringResource(R.string.common_error)) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { vm.clearError() }) { Text("OK") } },
        )
    }
}

@Composable
private fun ProjectCard(
    project: ProjectSummary,
    onClick: () -> Unit,
    onOpenTerminal: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onBackup: () -> Unit = {},
    onOpenChat: () -> Unit = {},
    /** Qué hace la IA en este proyecto (ruedita, "te escribió", error). */
    ai: dev.rustdroid.ide.ai.ChatStore.Activity? = null,
    /** R4A: false = la IA está apagada en Opciones, sin botón AI. */
    showAi: Boolean = true,
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (project.external) {
                        Icon(
                            RdIcons.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.height(16.dp).width(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        project.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
                if (project.unreachable) Text(
                    stringResource(R.string.home_unreachable_card),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                ) else Text(
                    stringResource(R.string.home_modified, fmt.format(Date(project.lastModifiedMs))) +
                        when {
                            project.dependencyCount >= 0 -> stringResource(R.string.home_deps_count, project.dependencyCount)
                            project.external -> stringResource(R.string.home_no_manifest)
                            else -> stringResource(R.string.home_manifest_unreadable)
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // R4A: folders opened in place show where they live; projects in
                // R4A's own storage don't (their path is internal and only noise)
                if (project.external) Text(
                    project.dir.path,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                // R4A: la IA trabajando o con algo sin leer en este proyecto
                when {
                    ai?.working == true -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        androidx.compose.material3.CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.home_ai_working), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    ai?.unread == true -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        val c = if (ai.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        Box(Modifier.size(8.dp).background(c, androidx.compose.foundation.shape.CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(if (ai.error) R.string.home_ai_error else R.string.home_ai_done),
                            style = MaterialTheme.typography.labelSmall,
                            color = c,
                        )
                    }
                }
            }
            // R4A: AI abre el proyecto con el chat; ⋮ junta Cambiar nombre, Terminal y Borrar
            if (showAi) IconButton(onClick = onOpenChat) {
                dev.rustdroid.ide.ui.chat.AiBadge(
                    color = MaterialTheme.colorScheme.primary,
                    contentDescription = stringResource(R.string.home_open_chat_cd, project.name),
                )
            }
            Box {
                var menu by remember { mutableStateOf(false) }
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.editor_more), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (!project.external) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(stringResource(R.string.home_rename_cd)) },
                            leadingIcon = { Icon(Icons.Filled.Edit, null) },
                            onClick = { menu = false; onRename() },
                        )
                    }
                    if (!project.unreachable) androidx.compose.material3.DropdownMenuItem(
                        text = { Text(stringResource(R.string.terminal_title)) },
                        leadingIcon = { Icon(RdIcons.Terminal, null) },
                        onClick = { menu = false; onOpenTerminal() },
                    )
                    if (!project.unreachable) androidx.compose.material3.DropdownMenuItem(
                        text = { Text(stringResource(R.string.backup_menu)) },
                        leadingIcon = { Icon(RdIcons.Folder, null) },
                        onClick = { menu = false; onBackup() },
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = {
                            Text(
                                if (project.external) stringResource(R.string.home_remove_cd) else stringResource(R.string.common_delete),
                                color = MaterialTheme.colorScheme.error,
                            )
                        },
                        leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
    }
}

/**
 * Landing dialog for a folder picked to be opened IN PLACE: the folder is
 * never copied or moved — RustDroid edits it where it lives. Folders
 * without a manifest can be turned into a cargo project right there
 * (Cargo.toml + src/main.rs written into the folder, only when missing),
 * or opened for plain editing.
 */
@Composable
private fun AdoptFolderDialog(
    dir: File,
    busy: Boolean,
    onAdopt: (withCargo: Boolean, packageName: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val hasManifest = File(dir, "Cargo.toml").isFile
    var name by remember(dir) {
        mutableStateOf(RsImport.suggestProjectName(dir.name + ".rs"))
    }
    val nameOk = name.matches(Regex("[a-zA-Z][a-zA-Z0-9_-]*"))

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.home_open_in_place_title, dir.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.home_open_in_place_body),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    dir.path,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!hasManifest) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        enabled = !busy,
                        label = { Text(stringResource(R.string.home_package_name)) },
                        isError = name.isNotEmpty() && !nameOk,
                        supportingText = {
                            if (name.isNotEmpty() && !nameOk) {
                                Text(stringResource(R.string.common_name_rule))
                            }
                        },
                    )
                }
                if (busy) {
                    Text(stringResource(R.string.home_opening), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            if (hasManifest) {
                TextButton(
                    onClick = { onAdopt(false, name) },
                    enabled = !busy,
                ) { Text(stringResource(R.string.common_open)) }
            } else {
                TextButton(
                    onClick = { onAdopt(true, name) },
                    enabled = !busy && nameOk,
                ) { Text(stringResource(R.string.home_add_manifest)) }
            }
        },
        dismissButton = {
            if (!hasManifest) {
                // plain-folder mode: edit files, no cargo scaffold
                TextButton(
                    onClick = { onAdopt(false, name) },
                    enabled = !busy,
                ) { Text(stringResource(R.string.home_just_edit)) }
            } else {
                TextButton(onClick = { if (!busy) onDismiss() }, enabled = !busy) { Text(stringResource(R.string.common_cancel)) }
            }
        },
    )
}

@Composable
private fun NewProjectDialog(
    busy: Boolean,
    log: String?,
    onCreate: (String, ProjectTemplate) -> Unit,
    onDismiss: () -> Unit,
    onRestore: () -> Unit = {},
) {
    var name by remember { mutableStateOf("") }
    var template by remember { mutableStateOf(ProjectTemplate.CONSOLE) }
    val nameOk = name.matches(Regex("[a-zA-Z][a-zA-Z0-9_-]*"))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_new_cargo_project)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.common_name)) },
                    singleLine = true,
                    enabled = !busy,
                    isError = name.isNotEmpty() && !nameOk,
                    supportingText = {
                        if (name.isNotEmpty() && !nameOk) Text(stringResource(R.string.common_name_rule))
                    },
                )
                // R4A: plantillas — una tarjeta por plantilla, se elige una
                Text(stringResource(R.string.tpl_pick), style = MaterialTheme.typography.labelLarge)
                // R4A: hay más plantillas abajo de macroquad y no se notaba:
                // barrita a la derecha y bordes que se desvanecen donde sigue la lista
                val tplScroll = rememberScrollState()
                Column(
                    Modifier
                        .selectableGroup()
                        .heightIn(max = 340.dp)
                        .scrollHints(tplScroll, MaterialTheme.colorScheme.primary)
                        .verticalScroll(tplScroll)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ProjectTemplate.entries.forEach { t ->
                        TemplateOption(t, selected = t == template, enabled = !busy) { template = t }
                    }
                }
                // R4A: o traer un proyecto de una copia de seguridad
                TextButton(onClick = onRestore, enabled = !busy) {
                    Icon(RdIcons.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.restore_button))
                }
                if (busy) {
                    Text(stringResource(R.string.home_running_cargo_new), style = MaterialTheme.typography.bodySmall)
                }
                if (log != null) {
                    Text(
                        log.takeLast(800),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 10,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name, template) },
                enabled = !busy && nameOk,
            ) { Text(stringResource(R.string.common_create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** R4A: one template card in Nuevo proyecto: radio, name, one line, internet note. */
@Composable
private fun TemplateOption(t: ProjectTemplate, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape,
            )
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(t.title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(t.description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (t.needsInternet) {
                Text(
                    stringResource(R.string.tpl_needs_internet),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
    }
}

@Composable
private fun RenameDialog(initial: String, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val nameOk = name.matches(Regex("[a-zA-Z][a-zA-Z0-9_-]*"))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                isError = name.isNotEmpty() && !nameOk,
            )
        },
        confirmButton = {
            TextButton(onClick = { onRename(name) }, enabled = nameOk) { Text(stringResource(R.string.home_rename_cd)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** R4A: Ferrdroid saluda una sola vez por sesión de la app (no cada vez que volvés al inicio). */
private object FerrdroidGreeting { var done = false }

/**
 * R4A: señales de que una lista sigue: el contenido se desvanece arriba/abajo
 * donde hay más, y una barrita fina a la derecha muestra dónde estás.
 * Va ANTES de verticalScroll(state) en la cadena de modificadores.
 */
private fun Modifier.scrollHints(state: androidx.compose.foundation.ScrollState, barColor: androidx.compose.ui.graphics.Color): Modifier =
    this
        .graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            if (state.maxValue == 0) return@drawWithContent
            val fade = 28.dp.toPx()
            val clear = androidx.compose.ui.graphics.Color.Transparent
            val solid = androidx.compose.ui.graphics.Color.Black
            if (state.value > 0) drawRect(
                androidx.compose.ui.graphics.Brush.verticalGradient(0f to clear, 1f to solid, startY = 0f, endY = fade),
                size = androidx.compose.ui.geometry.Size(size.width, fade),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
            if (state.value < state.maxValue) drawRect(
                androidx.compose.ui.graphics.Brush.verticalGradient(0f to solid, 1f to clear, startY = size.height - fade, endY = size.height),
                topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - fade),
                size = androidx.compose.ui.geometry.Size(size.width, fade),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
            // barrita: alto proporcional a lo visible, posición según el scroll
            val viewport = size.height
            val total = viewport + state.maxValue
            val barH = (viewport * viewport / total).coerceAtLeast(24.dp.toPx())
            val barY = (viewport - barH) * state.value / state.maxValue
            val barW = 3.dp.toPx()
            drawRoundRect(
                barColor.copy(alpha = 0.7f),
                topLeft = androidx.compose.ui.geometry.Offset(size.width - barW, barY),
                size = androidx.compose.ui.geometry.Size(barW, barH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2),
            )
        }
