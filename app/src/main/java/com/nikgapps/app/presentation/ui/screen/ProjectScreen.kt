package com.nikgapps.app.presentation.ui.screen

import com.nikgapps.app.presentation.ui.component.GlassTonalButton as FilledTonalButton

import com.nikgapps.app.presentation.ui.component.GlassButton as Button

import com.nikgapps.app.presentation.ui.component.GlassScreenSurface
import com.nikgapps.app.presentation.ui.component.glassTopAppBarColors
import com.nikgapps.app.presentation.ui.component.GlassScaffold
import com.nikgapps.app.presentation.ui.component.GlassSurface
import com.nikgapps.app.presentation.ui.component.GlassCard
import com.nikgapps.app.presentation.ui.component.AppIcons
import com.nikgapps.app.data.DisplayPrefs
import android.content.pm.PackageManager
import android.os.Build
import android.provider.OpenableColumns
import android.widget.Toast
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import kotlin.math.roundToInt
import androidx.navigation.NavHostController
import com.nikgapps.app.data.*
import com.nikgapps.app.presentation.navigation.appConfigRoute
import com.nikgapps.app.presentation.navigation.buildZipRoute
import com.nikgapps.app.presentation.navigation.projectRoute
import com.nikgapps.app.registry.*
import com.nikgapps.app.presentation.ui.component.StockAppRemovalDialog
import com.nikgapps.app.presentation.ui.component.HeaderActionPill
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.automirrored.outlined.Sort
import com.nikgapps.app.utils.AppDiagnostics
import com.nikgapps.app.utils.network.EliteMembershipRepository
import com.nikgapps.app.network.LocalInternetAvailable
import com.nikgapps.app.utils.network.GitHubBuildAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date

internal data class RegistryDeviceStatus(
    val installed: Boolean,
    val versionName: String? = null,
    val versionCode: Long? = null
)

private enum class PackageSort(val label: String) {
    NAME("Name"),
    INSTALLED("Install status"),
    SELECTED("Selection status")
}

private enum class SelectionFilter(val label: String) {
    BOTH("Both"),
    SELECTED("Selected"),
    UNSELECTED("Unselected")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectScreen(projectId: String, autoBuild: Boolean = false, navController: NavHostController) {
    val context = LocalActivity.current ?: return
    val isOnline = LocalInternetAvailable.current
    val repository = remember { BuildProjectRepository(context) }
    var project by remember(projectId) { mutableStateOf(repository.getProjects().firstOrNull { it.id == projectId }) }
    var metadata by remember { mutableStateOf<RegistryMetadata?>(null) }
    var metadataRefreshes by rememberSaveable(projectId) { mutableIntStateOf(0) }
    var consumedMetadataRefreshes by rememberSaveable(projectId) { mutableIntStateOf(0) }
    var metadataLoading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var packageSort by rememberSaveable(projectId) { mutableStateOf(PackageSort.NAME) }
    var sortDescending by rememberSaveable(projectId) { mutableStateOf(false) }
    var installedOnly by rememberSaveable(projectId) { mutableStateOf(false) }
    var selectionFilter by rememberSaveable(projectId) { mutableStateOf(SelectionFilter.BOTH) }
    var sortExpanded by rememberSaveable(projectId) { mutableStateOf(false) }
    var filterExpanded by rememberSaveable(projectId) { mutableStateOf(false) }
    var notificationsExpanded by rememberSaveable(projectId) { mutableStateOf(false) }
    var showBuildSummary by rememberSaveable(projectId) { mutableStateOf(false) }
    var debloaterOpen by rememberSaveable(projectId) { mutableStateOf(false) }
    var expandedAppSets by rememberSaveable(projectId) { mutableStateOf(emptyList<String>()) }
    var searchInput by rememberSaveable(projectId, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue())
    }
    val searchQuery = searchInput.text
    var searchVisible by rememberSaveable(projectId) { mutableStateOf(false) }
    var quotaClock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val previewNonElite = com.nikgapps.app.data.DisplayPrefs.nonElitePreviewEnabled
    var eliteMember by remember(previewNonElite) { mutableStateOf(false) }
    var resettingEliteQuota by remember { mutableStateOf(false) }
    var confirmEliteResetRemaining by remember { mutableStateOf<Int?>(null) }
    var autoBuildConsumed by rememberSaveable(projectId, autoBuild) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val catalogRepository = remember { CatalogRepository(context.cacheDir) }
    var pendingConfig by rememberSaveable(projectId) { mutableStateOf<String?>(null) }
    var exportingConfig by remember { mutableStateOf(false) }
    var importingConfig by remember { mutableStateOf(false) }
    // A text/plain MIME type makes some document providers append .txt to .config.
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val content = pendingConfig
        pendingConfig = null
        if (uri != null && content != null) scope.launch {
            exportingConfig = true
            try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "wt")
                        ?: error("Cannot open the selected file")
                    val lfContent = content.replace("\r\n", "\n").replace('\r', '\n')
                    output.use { it.write(lfContent.toByteArray(Charsets.UTF_8)) }
                }
                Toast.makeText(context, "Config exported", Toast.LENGTH_SHORT).show()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Toast.makeText(context, error.message ?: "Unable to export config", Toast.LENGTH_LONG).show()
            } finally { exportingConfig = false }
        }
    }
    val searchFocusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val appsListState = rememberLazyListState()
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    BackHandler(enabled = searchVisible && !imeVisible) {
        searchInput = TextFieldValue("")
        searchVisible = false
        keyboard?.hide()
    }


    LaunchedEffect(searchVisible) {
        if (searchVisible) {
            searchInput = searchInput.copy(selection = TextRange(searchInput.text.length))
            searchFocusRequester.requestFocus()
            keyboard?.show()
        }
    }
    LaunchedEffect(notificationsExpanded) {
        while (notificationsExpanded) {
            quotaClock = System.currentTimeMillis()
            delay(30_000L)
        }
    }
    LaunchedEffect(notificationsExpanded, GithubPrefs.username, isOnline, previewNonElite) {
        eliteMember = false
        if (notificationsExpanded && isOnline && GithubPrefs.username.isNotBlank()) {
            try {
                eliteMember = EliteMembershipRepository.isElite(GithubPrefs.username)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Only offer a reset after a successful membership lookup.
            }
        }
    }

    val current = project
    LaunchedEffect(current?.androidVersion, current?.architecture, current?.defaultChannel, isOnline, metadataRefreshes) {
        if (current == null) return@LaunchedEffect
        if (!isOnline) {
            metadata = null
            loadError = "Internet connection is required to list the supported packages"
            return@LaunchedEffect
        }
        loadError = null
        metadataLoading = true
        val forceRefresh = metadataRefreshes > consumedMetadataRefreshes
        try { metadata = catalogRepository.load(catalogAndroidVersion(current.androidVersion.displayName),
            current.defaultChannel, current.architecture.value, forceRefresh = forceRefresh) }
        catch (e: Exception) { loadError = e.message ?: "Unable to load the NikGapps catalog" }
        finally {
            if (forceRefresh) consumedMetadataRefreshes = metadataRefreshes
            metadataLoading = false
        }
    }
    if (current == null) { Text("Project not found", Modifier.padding(24.dp)); return }
    val registry = metadata
    val selectedAppSet = registry?.appSets?.appSets?.firstOrNull { it.id == current.selectedAppSetId }
        ?: registry?.appSets?.appSets?.firstOrNull()
    val packageAppSets = registry?.let { loaded ->
        loaded.appSets.appSets.flatMap { appSet ->
            loaded.catalog.publicPackages(appSet).map { pkg -> pkg.id to appSet }
        }.groupBy({ it.first }, { it.second })
    }.orEmpty()
    val displayedPackages = registry?.catalog?.packages?.filter { it.id in packageAppSets }.orEmpty()
    val unavailable = registry?.let { unavailableProjectPackages(current, it) }.orEmpty()

    LaunchedEffect(registry, selectedAppSet?.id) {
        if (registry != null && selectedAppSet != null && unavailable.isEmpty()) {
            val packageOwners = current.selectedPackageAppSets.toMutableMap()
            current.selectedAppIds.forEach { id ->
                val validOwners = packageAppSets[id].orEmpty()
                if (packageOwners[id] !in validOwners.map { it.id }) {
                    packageOwners[id] = validOwners.firstOrNull()?.id ?: selectedAppSet.id
                }
            }
            val normalized = current.copy(selectedAppSetId = selectedAppSet.id, selectedPackageAppSets = packageOwners)
            if (normalized != current) { repository.updateProject(normalized); project = normalized }
        }
    }
    val catalogPackages = registry?.catalog?.packages.orEmpty()
    val deviceStatuses by produceState<Map<String, RegistryDeviceStatus>>(emptyMap(), catalogPackages) {
        value = withContext(Dispatchers.IO) { catalogPackages.associate { pkg ->
            val info = pkg.versions.values.asSequence().mapNotNull { version ->
                version.packageName?.let { packageName -> runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) context.packageManager.getPackageInfo(
                        packageName, PackageManager.PackageInfoFlags.of(0))
                    else @Suppress("DEPRECATION") context.packageManager.getPackageInfo(packageName, 0)
                }.getOrNull() }
            }.firstOrNull()
            pkg.id to if (info == null) RegistryDeviceStatus(false) else RegistryDeviceStatus(
                installed = true,
                versionName = info.versionName,
                versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
                    else @Suppress("DEPRECATION") info.versionCode.toLong()
            )
        } }
    }
    val sortedPackages = remember(displayedPackages, packageAppSets, deviceStatuses, packageSort, sortDescending, installedOnly,
        selectionFilter, current.selectedAppIds, searchQuery) {
        val query = searchQuery.trim().lowercase()
        val filtered = displayedPackages.filter { pkg ->
            (query.isEmpty() || pkg.name.lowercase().contains(query) || pkg.id.lowercase().contains(query) ||
                packageAppSets[pkg.id].orEmpty().any { it.name.lowercase().contains(query) } ||
                pkg.versions.values.any { it.packageName?.lowercase()?.contains(query) == true }) &&
            (!installedOnly || deviceStatuses[pkg.id]?.installed == true)
        }
        when (packageSort) {
            PackageSort.NAME -> filtered.sortedBy { it.name.lowercase() }.let { if (sortDescending) it.reversed() else it }
            PackageSort.INSTALLED -> (if (sortDescending)
                compareByDescending<CatalogPackage> { deviceStatuses[it.id]?.installed == true }
                else compareBy<CatalogPackage> { deviceStatuses[it.id]?.installed == true })
                .thenBy { it.name.lowercase() }.let(filtered::sortedWith)
            PackageSort.SELECTED -> (if (sortDescending)
                compareByDescending<CatalogPackage> { it.id in current.selectedAppIds }
                else compareBy<CatalogPackage> { it.id in current.selectedAppIds })
                .thenBy { it.name.lowercase() }.let(filtered::sortedWith)
        }
    }

    fun save(value: BuildProject) {
        val adjusted = if ((value.selectedAppIds != current.selectedAppIds || value.selectedPackageAppSets != current.selectedPackageAppSets ||
            value.keepAospCounterparts != current.keepAospCounterparts || value.debloatTargets != current.debloatTargets) && value.configSnapshot == current.configSnapshot)
            value.copy(configSnapshot = null) else value
        val saved = if ((value.configVersion == null || current.selectedAppIds.isEmpty() || value.configVersion == metadata?.builderAssets?.get(RegistryZipAssembler.CONFIG_TEMPLATE)?.configVersion) && metadata != null) adjusted.withCurrentConfig(requireNotNull(metadata)) else adjusted
        repository.updateProject(saved); project = saved
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            importingConfig = true
            try {
                val updated = withContext(Dispatchers.IO) {
                    val filename = context.contentResolver.query(uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
                    }
                    require(filename?.endsWith(".config", ignoreCase = true) == true) {
                        "Select a .config file to import"
                    }
                    val loaded = catalogRepository.load(catalogAndroidVersion(current.androidVersion.displayName),
                        current.defaultChannel, current.architecture.value, forceRefresh = true)
                    require(!loaded.fromCache) { "Unable to verify the latest config version. Please try again online." }
                    val template = AndroidBuilderAssetSource(context, loaded.builderAssets)
                        .registryAsset(RegistryZipAssembler.CONFIG_TEMPLATE).decodeToString()
                    val content = (context.contentResolver.openInputStream(uri)
                        ?: error("Cannot open the selected config")).bufferedReader(Charsets.UTF_8).use { reader ->
                        val chars = CharArray(262145)
                        var count = 0
                        while (count < chars.size) {
                            val read = reader.read(chars, count, chars.size - count)
                            if (read == -1) break
                            count += read
                        }
                        require(count <= 262144) { "Config file is too large" }
                        String(chars, 0, count)
                    }
                    NikGappsConfigImporter.forProject(content, template, current, loaded)
                }
                save(updated)
                Toast.makeText(context, "Imported ${updated.selectedAppIds.size} packages", Toast.LENGTH_SHORT).show()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Toast.makeText(context, error.message ?: "Unable to import config", Toast.LENGTH_LONG).show()
            } finally { importingConfig = false }
        }
    }
    fun keepAospCounterpart(id: String, keep: Boolean, appSetId: String) {
        save(current.withStockAppPreference(id, appSetId, keep))
    }
    fun exportConfig() {
        if (metadata == null) return
        scope.launch {
            exportingConfig = true
            try {
                pendingConfig = withContext(Dispatchers.IO) {
                    val loaded = catalogRepository.load(catalogAndroidVersion(current.androidVersion.displayName),
                        current.defaultChannel, current.architecture.value, forceRefresh = true)
                    val template = AndroidBuilderAssetSource(context, loaded.builderAssets)
                        .registryAsset(RegistryZipAssembler.CONFIG_TEMPLATE).decodeToString()
                    if (projectUpdate(current, loaded).kind == ProjectUpdateKind.INCOMPATIBLE)
                        recoveryProjectConfig(current, loaded)
                    else NikGappsConfigExporter.forProject(template, current, loaded)
                }
                exportLauncher.launch("${current.name}.config")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                pendingConfig = null
                Toast.makeText(context, error.message ?: "Unable to prepare config", Toast.LENGTH_LONG).show()
            } finally { exportingConfig = false }
        }
    }
    fun openPackage(id: String) {
        AppDiagnostics.info("navigation", "package_details_opened", mapOf("package" to id))
        navController.navigate(appConfigRoute(projectId, id)) { launchSingleTop = true }
    }
    fun selectPackages(ids: Set<String>, enabled: Boolean, owner: CatalogAppSet? = null) {
        if (!isOnline) {
            Toast.makeText(context, "Internet connection is required to select apps", Toast.LENGTH_LONG).show()
            return
        }
        AppDiagnostics.info("selection", if (enabled) "packages_selected" else "packages_cleared",
            mapOf("project" to projectId.take(8), "count" to ids.size, "appSet" to owner?.id))
        save(selectProjectPackages(current, ids, enabled, owner?.id,
            packageAppSets.mapNotNull { (id, sets) -> sets.firstOrNull()?.id?.let { id to it } }.toMap()))
    }
    fun startBuild(confirmed: Boolean = false) {
        val loaded = metadata ?: return
        if (projectUpdate(current, loaded).kind == ProjectUpdateKind.INCOMPATIBLE) return
        val validation = runCatching { DebloaterConfig.validate(current.debloatTargets,
            DebloaterConfig.conflicts(catalogPackages.filter { it.id in current.selectedAppIds }, current.keepAospCounterparts)) }
        if (validation.isFailure) {
            Toast.makeText(context, validation.exceptionOrNull()?.message, Toast.LENGTH_LONG).show()
            return
        }
        if (confirmed) navController.navigate(buildZipRoute(projectId)) { launchSingleTop = true }
        else showBuildSummary = true
    }

    LaunchedEffect(autoBuild, metadata) {
        if (autoBuild && !autoBuildConsumed && metadata != null && unavailable.isEmpty() && projectUpdate(current, requireNotNull(metadata)).kind != ProjectUpdateKind.INCOMPATIBLE) {
            autoBuildConsumed = true
            startBuild()
        }
    }

    if (registry != null && projectUpdate(current, registry).kind == ProjectUpdateKind.INCOMPATIBLE) {
        var confirmDelete by remember { mutableStateOf(false) }
        GlassScaffold(topBar = { TopAppBar(colors = glassTopAppBarColors(),
            title = { Text(current.name) },
            navigationIcon = { IconButton(onClick = navController::navigateUp) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
            } },
            actions = { com.nikgapps.app.presentation.navigation.HelpIconButton() }
        ) }) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(AppIcons.Info, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                                Text("Outdated project", style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                            Text("Read only · ${current.androidVersion.displayName}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onErrorContainer)
                            Text(projectUpdate(current, registry).message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
                item {
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(if (unavailable.isEmpty()) "Configuration needs review" else "Unavailable packages (${unavailable.size})",
                                style = MaterialTheme.typography.titleMedium)
                            if (unavailable.isEmpty()) Text("Review the exported configuration against version ${registry.builderAssets[RegistryZipAssembler.CONFIG_TEMPLATE]?.configVersion ?: "latest"} before importing it into a new project.")
                            unavailable.sorted().forEachIndexed { index, packageId ->
                                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(packageId.split('_').joinToString(" ") { word ->
                                        word.replaceFirstChar { it.uppercase() }
                                    }, style = MaterialTheme.typography.bodyLarge)
                                    Text(packageId, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                item {
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text("What would you like to do?", style = MaterialTheme.typography.titleMedium)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    exportConfig()
                                }, modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Text("Export config", maxLines = 1)
                                }
                                OutlinedButton(onClick = navController::navigateUp,
                                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Text("Keep", maxLines = 1)
                                }
                                OutlinedButton(onClick = { confirmDelete = true },
                                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Text("Delete", maxLines = 1,
                                        color = MaterialTheme.colorScheme.error)
                                }
                            }
                            Text("Edit the exported config to match the latest definitions, then choose Import config when creating a new project.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
            title = { Text("Delete outdated project?") },
            text = { Text("This cannot be undone. Export the configuration first if you want to recreate the project.") },
            confirmButton = { TextButton(onClick = {
                repository.deleteProject(current.id)
                confirmDelete = false
                navController.navigateUp()
            }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
        return
    }

    DebloaterSettings(current.id, current.name, current.debloatTargets,
        DebloaterConfig.conflicts(catalogPackages.filter { it.id in current.selectedAppIds }, current.keepAospCounterparts),
        visible = debloaterOpen, onDismiss = { debloaterOpen = false },
        onApply = { save(current.copy(debloatTargets = it)) })

    if (showBuildSummary) androidx.compose.ui.window.Dialog(
        onDismissRequest = { showBuildSummary = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        var expandedReviewAppSets by remember { mutableStateOf(emptySet<String>()) }
        val installEstimate = remember(current, registry) {
            registry?.let { runCatching { projectInstallSize(current, it) }.getOrNull() }
        }
        val groups = displayedPackages.filter { it.id in current.selectedAppIds }.groupBy { pkg ->
            packageAppSets[pkg.id].orEmpty().firstOrNull {
                isSelectedInAppSet(current, pkg.id, it.id)
            }
        }.entries.sortedWith(compareBy<Map.Entry<CatalogAppSet?, List<CatalogPackage>>> {
            it.key?.let { set -> registry?.catalog?.publicPackages(set).orEmpty().size }?.let { count -> count <= 1 } ?: true
        }.thenBy { it.key?.name?.lowercase().orEmpty() })
        val appSetCount = groups.count { group ->
            group.key?.let { registry?.catalog?.publicPackages(it).orEmpty().size > 1 } == true
        }
        GlassScreenSurface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Review build", style = MaterialTheme.typography.headlineMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Text(current.name, style = MaterialTheme.typography.titleLarge,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${current.androidVersion.displayName} · $appSetCount AppSets · ${current.selectedAppIds.size} packages",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                GlassSurface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Approx. installed size", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(installEstimate?.let {
                            if (it.complete) "≈ ${formatInstallSize(it.knownBytes)}"
                            else "At least ${formatInstallSize(it.knownBytes)} · ${it.missingPackages} sizes unavailable"
                        } ?: "Unavailable", style = MaterialTheme.typography.titleMedium)
                        installEstimate?.partitions?.takeIf { it.isNotEmpty() }?.let { partitions ->
                            Text(partitions.entries.joinToString(" · ") { "${it.key}: ${formatInstallSize(it.value)}" },
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Text("Includes dependencies. Excludes temporary space, filesystem overhead and space reclaimed by removals.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    groups.forEach { (set, packages) ->
                        val isGroup = set?.let { registry?.catalog?.publicPackages(it).orEmpty().size > 1 } == true
                        val expanded = set?.id in expandedReviewAppSets
                        item(key = "review:${set?.id ?: "other-packages"}") {
                            Column {
                                if (isGroup) AppSetHeader(name = set?.name.orEmpty(),
                                    packageCount = set?.let { registry?.catalog?.publicPackages(it).orEmpty().size } ?: packages.size,
                                    selectedCount = packages.size, expanded = expanded, enabled = true,
                                    onToggleExpanded = {
                                        set?.id?.let { id -> expandedReviewAppSets =
                                            if (expanded) expandedReviewAppSets - id else expandedReviewAppSets + id }
                                    }, onToggleSelection = null, showSelectionIndicators = false)
                                AppSetContents(expanded = !isGroup || expanded, nested = isGroup) {
                                    packages.forEachIndexed { index, pkg -> key(pkg.id) {
                                        ProjectPackageCard(pkg, deviceStatuses[pkg.id] ?: RegistryDeviceStatus(false),
                                            selected = true, onOpen = {}, onSelected = {},
                                            keepAosp = pkg.id in current.keepAospCounterparts, onKeepAospChange = {},
                                            readOnly = true, embedded = isGroup)
                                        if (isGroup && index < packages.lastIndex) HorizontalDivider(
                                            Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                                    } }

                                }
                            }
                        }

                    }
                    if (current.debloatTargets.isNotEmpty()) item(key = "review-debloater") {
                        DebloaterReviewTargets(current.debloatTargets)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { showBuildSummary = false },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(16.dp)) {
                        Text("Cancel", style = MaterialTheme.typography.labelLarge)
                    }
                    Button(enabled = isOnline && current.selectedAppIds.isNotEmpty(), onClick = {
                        showBuildSummary = false
                        startBuild(confirmed = true)
                    }, modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(16.dp)) {
                        Icon(Icons.Default.Inventory2, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Build ZIP", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }

    GlassScaffold(topBar = { TopAppBar(colors = glassTopAppBarColors(), title = {}, navigationIcon = {
        IconButton(onClick = { navController.navigateUp() }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
        }
    }, actions = {
        HeaderActionPill {
        IconButton(onClick = {
            notificationsExpanded = !notificationsExpanded
            sortExpanded = false
            filterExpanded = false
        }) {
            val quotaStatus = BuildQuotaRepository(context).status(quotaClock)
            Box(Modifier.size(32.dp)) {
                Icon(
                    Icons.Outlined.DataUsage,
                    if (notificationsExpanded) "Close project updates" else
                        "Build usage, ${quotaStatus.remaining} of ${quotaStatus.limit} builds available",
                    modifier = Modifier.align(Alignment.Center).size(24.dp)
                )
                if (quotaStatus.remaining < quotaStatus.limit) {
                    Badge(
                        modifier = Modifier.align(Alignment.TopEnd),
                        containerColor = if (quotaStatus.remaining == 0) MaterialTheme.colorScheme.error
                            else BadgeDefaults.containerColor,
                        contentColor = if (quotaStatus.remaining == 0) MaterialTheme.colorScheme.onError
                            else MaterialTheme.colorScheme.onError
                    ) {
                        Text(quotaStatus.remaining.toString())
                    }
                }
            }
        }
        IconButton(onClick = {
            sortExpanded = !sortExpanded
            filterExpanded = false
            notificationsExpanded = false
        }) {
            Icon(Icons.AutoMirrored.Outlined.Sort, if (sortExpanded) "Close sort options" else "Sort apps")
        }
        com.nikgapps.app.presentation.navigation.HelpIconButton(reserveTrailingSlot = false)
        IconButton(onClick = {
            filterExpanded = !filterExpanded
            sortExpanded = false
            notificationsExpanded = false
        }) {
            Icon(Icons.Outlined.FilterAlt, if (filterExpanded) "Close filter options" else "Filter apps")
        }
        }
    }) }, bottomBar = {
        if (metadata != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ProjectActionDock(
                    actions = buildList {
                        if (current.selectedAppIds.isEmpty()) {
                            add(ProjectDockAction(
                                if (importingConfig) "Importing…" else "Import config", Icons.Default.FileUpload,
                                enabled = !importingConfig && !exportingConfig && isOnline,
                                onClick = { importLauncher.launch(arrayOf("text/plain", "application/octet-stream",
                                    "application/x-config", "text/x-config")) }))
                        } else {
                            add(ProjectDockAction("Debloater", Icons.Default.DeleteOutline,
                                configured = current.debloatTargets.isNotEmpty(),
                                onClick = { debloaterOpen = true }))
                            add(ProjectDockAction(if (exportingConfig) "Exporting…" else "Export config",
                                Icons.Default.FileDownload, enabled = !exportingConfig && !importingConfig,
                                onClick = ::exportConfig))
                        }
                        add(ProjectDockAction(if (searchVisible) "Close search" else "Search",
                            if (searchVisible) Icons.Default.SearchOff else Icons.Default.Search,
                            onClick = {
                                if (searchVisible) {
                                    searchInput = TextFieldValue("")
                                    searchVisible = false
                                    keyboard?.hide()
                                } else {
                                    searchVisible = true
                                }
                                sortExpanded = false
                                filterExpanded = false
                                notificationsExpanded = false
                            }))
                        if (current.selectedAppIds.isEmpty()) {
                            add(ProjectDockAction("Debloater", Icons.Default.DeleteOutline,
                                configured = current.debloatTargets.isNotEmpty(),
                                onClick = { debloaterOpen = true }))
                        } else {
                            add(ProjectDockAction("Build ZIP", Icons.Default.Inventory2,
                                count = current.selectedAppIds.size,
                                onClick = {
                                    if (!isOnline) Toast.makeText(context,
                                        "Internet connection is required before building the ZIP", Toast.LENGTH_LONG).show()
                                    else {
                                        AppDiagnostics.info("navigation", "build_opened",
                                            mapOf("project" to projectId.take(8), "selected" to current.selectedAppIds.size))
                                        startBuild()
                                    }
                                }))
                        }
                    },
                    modifier = Modifier.widthIn(max = 448.dp).fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }) { padding ->
        Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(padding)) {
            AnimatedVisibility(
                visible = sortExpanded || filterExpanded || notificationsExpanded,
                enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()
            ) {
                val glassUpdatesPanel = DisplayPrefs.useLiquidGlass && !sortExpanded && !filterExpanded
                GlassSurface(
                    shape = if (glassUpdatesPanel) RoundedCornerShape(18.dp)
                        else RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    tonalElevation = 3.dp,
                    glass = glassUpdatesPanel,
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = if (glassUpdatesPanel) 16.dp else 0.dp)
                        .animateContentSize()
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(when {
                            sortExpanded -> "Sort apps"
                            filterExpanded -> "Filter apps"
                            else -> "Project updates"
                        }, style = MaterialTheme.typography.labelLarge)
                        if (sortExpanded) {
                            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(48.dp)) {
                                PackageSort.entries.forEachIndexed { index, option ->
                                    SegmentedButton(
                                        selected = packageSort == option,
                                        onClick = { packageSort = option },
                                        shape = SegmentedButtonDefaults.itemShape(index, PackageSort.entries.size)
                                    ) { Text(option.label, maxLines = 1) }
                                }
                            }
                            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(48.dp)) {
                                listOf(false to "Ascending", true to "Descending").forEachIndexed { index, (descending, label) ->
                                    SegmentedButton(
                                        selected = sortDescending == descending,
                                        onClick = { sortDescending = descending },
                                        shape = SegmentedButtonDefaults.itemShape(index, 2)
                                    ) { Text(label) }
                                }
                            }
                        } else if (filterExpanded) {
                            FilterChip(
                                selected = installedOnly,
                                onClick = { installedOnly = !installedOnly },
                                label = { Text("Installed only") },
                                leadingIcon = { Icon(Icons.Default.PhoneAndroid, null, Modifier.size(16.dp)) },
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            )
                            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(48.dp)) {
                                SelectionFilter.entries.forEachIndexed { index, option ->
                                    SegmentedButton(
                                        selected = selectionFilter == option,
                                        onClick = { selectionFilter = option },
                                        shape = SegmentedButtonDefaults.itemShape(index, SelectionFilter.entries.size)
                                    ) { Text(option.label, maxLines = 1) }
                                }
                            }
                        } else {
                            val releaseDate = metadata?.release?.createdAt?.take(10)
                            val quotaStatus = BuildQuotaRepository(context).status(quotaClock)
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(Icons.Default.NewReleases, null, Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(metadata?.release?.let {
                                        "Apps are from release ${releaseDate ?: it.id}."
                                    } ?: "Release information is not available yet.",
                                        style = MaterialTheme.typography.bodyMedium)
                                    val fetchedAt = metadata?.fetchedAtMillis
                                    val nextFetchAt = fetchedAt?.plus(CatalogRepository.CACHE_TTL_MILLIS)
                                    Text(
                                        buildString {
                                            append("App data is cached for 30 minutes. Refresh manually to check now.")
                                            when {
                                                nextFetchAt == null -> Unit
                                                quotaClock >= nextFetchAt -> append(
                                                    " The next screen or build load will check for updates."
                                                )
                                                else -> append(
                                                    " The next network fetch is eligible at ${
                                                        DateFormat.getTimeFormat(context).format(Date(nextFetchAt))
                                                    } and runs when this screen or a build next loads."
                                                )
                                            }
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(Icons.Default.Inventory2, null, Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        if (quotaStatus.remaining == 0)
                                            "Build limit reached · 0 of ${quotaStatus.limit} builds available."
                                        else
                                            "${quotaStatus.remaining} of ${quotaStatus.limit} builds available.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (quotaStatus.remaining == 0) MaterialTheme.colorScheme.error
                                            else MaterialTheme.colorScheme.onSurface
                                    )
                                    val resetsAt = quotaStatus.resetsAtMillis
                                    if (resetsAt != null) {
                                        val resetTime = DateFormat.getTimeFormat(context).format(Date(resetsAt))
                                        val remainingMillis = (resetsAt - quotaClock).coerceAtLeast(0L)
                                        val hours = remainingMillis / 3_600_000L
                                        val minutes = (remainingMillis % 3_600_000L) / 60_000L
                                        Text(
                                            "All ${quotaStatus.limit} slots reset together at $resetTime " +
                                                "(in ${if (hours > 0) "${hours}h " else ""}${minutes}m).",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        Text(
                                            "Your ${quotaStatus.windowMillis / 3_600_000L}-hour window starts after the first successful build.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        "Successful ZIP builds are reported with your GitHub username, device ID and build details. Reports are retried automatically if the service is unavailable.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (eliteMember) {
                                val nextReset = quotaStatus.nextEliteResetAtMillis
                                Text(
                                    when {
                                        nextReset != null -> "Elite reset available again at " +
                                            DateFormat.getTimeFormat(context).format(Date(nextReset)) + "."
                                        quotaStatus.eliteResetAvailable ->
                                            "Elite benefit: start a new six-hour window with your " +
                                                "${quotaStatus.remaining} remaining builds plus 6."
                                        else -> "Elite reset is unavailable for this six-hour period."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (eliteMember) FilledTonalButton(
                                    onClick = { confirmEliteResetRemaining = quotaStatus.remaining },
                                    enabled = isOnline && quotaStatus.eliteResetAvailable && !resettingEliteQuota,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                                ) { Text(if (resettingEliteQuota) "Checking Elite status…" else "Reset build window") }
                                FilledTonalButton(
                                    onClick = { metadataRefreshes++ },
                                    enabled = isOnline && !metadataLoading,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                                ) {
                                    Text(if (metadataLoading) "Refreshing…" else "Refresh app list")
                                }
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = searchVisible,
                enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()
            ) {
                com.nikgapps.app.presentation.ui.component.GlassSurface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                OutlinedTextField(
                    value = searchInput,
                    onValueChange = { searchInput = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(searchFocusRequester),
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    placeholder = { Text("Search apps") },
                    leadingIcon = {
                        Icon(Icons.Default.Search, "Search apps", tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingIcon = {
                        IconButton(onClick = {
                            if (searchInput.text.isNotEmpty()) {
                                searchInput = TextFieldValue("")
                            } else {
                                searchVisible = false
                                keyboard?.hide()
                            }
                        }) {
                            Icon(
                                Icons.Default.Close,
                                if (searchInput.text.isNotEmpty()) "Clear search" else "Close search"
                            )
                        }
                    },
                    supportingText = if (searchQuery.isNotBlank() && sortedPackages.isEmpty()) {{
                        Text("No apps match “${searchQuery.trim()}”")
                    }} else null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        cursorColor = MaterialTheme.colorScheme.primary
                    )
                )
                }
            }
            // Measuring a header-only/temporarily filtered list clamps the restored scroll index
            // to zero when returning from package details. Wait for both data sources first.
            if (registry == null || catalogPackages.any { it.id !in deviceStatuses }) {
                Box(Modifier.fillMaxWidth().weight(1f).padding(24.dp), contentAlignment = Alignment.Center) {
                    if (loadError != null) Text(loadError.orEmpty(), color = MaterialTheme.colorScheme.error)
                    else CircularProgressIndicator()
                }
            } else LazyColumn(
            state = appsListState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                Text("Choose your apps", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Outlined.Folder, null, Modifier.padding(top = 2.dp).size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text("${current.name} · ${current.androidVersion.displayName}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(16.dp))
                loadError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
                if (metadata == null && loadError == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
            }
                val groups = registry?.appSets?.appSets.orEmpty().map { set ->
                    set to sortedPackages.filter { pkg -> set in packageAppSets[pkg.id].orEmpty() &&
                        when (selectionFilter) {
                            SelectionFilter.BOTH -> true
                            SelectionFilter.SELECTED -> isSelectedInAppSet(current, pkg.id, set.id)
                            SelectionFilter.UNSELECTED -> !isSelectedInAppSet(current, pkg.id, set.id)
                        }
                    }
                }.filter { it.second.isNotEmpty() }
                val comparator = when (packageSort) {
                    PackageSort.NAME -> compareBy<Pair<CatalogAppSet, List<CatalogPackage>>> { it.first.name.lowercase() }
                    PackageSort.INSTALLED -> compareBy { group: Pair<CatalogAppSet, List<CatalogPackage>> ->
                        group.second.count { deviceStatuses[it.id]?.installed == true }
                    }
                    PackageSort.SELECTED -> compareBy { group: Pair<CatalogAppSet, List<CatalogPackage>> ->
                        group.second.count { isSelectedInAppSet(current, it.id, group.first.id) }
                    }
                }
                val sortedGroups = groups.sortedWith(comparator.thenBy { it.first.name.lowercase() })
                    .let { if (sortDescending) it.reversed() else it }
                    // Keep expandable AppSets first, independently of sort direction and filters.
                    .sortedBy { registry?.catalog?.publicPackages(it.first).orEmpty().size <= 1 }
                sortedGroups.forEach { (set, matches) ->
                    val ids = registry?.catalog?.publicPackages(set).orEmpty().mapTo(linkedSetOf()) { it.id }
                    val selectedCount = ids.count { isSelectedInAppSet(current, it, set.id) }
                    val expanded = set.id in expandedAppSets || searchQuery.isNotBlank()
                    if (ids.size == 1) {
                        val pkg = matches.singleOrNull { it.id in ids } ?: return@forEach
                        item(key = "appset:${set.id}") {
                            ProjectPackageCard(pkg, deviceStatuses[pkg.id] ?: RegistryDeviceStatus(false),
                                isSelectedInAppSet(current, pkg.id, set.id),
                                onOpen = { openPackage(pkg.id) },
                                keepAosp = pkg.id in current.keepAospCounterparts,
                                stockRemovals = pkg.stockAppRemovals(current, registry?.release),
                                onKeepAospChange = { keepAospCounterpart(pkg.id, it, set.id) },
                                onSelected = { selectPackages(setOf(pkg.id), it, set) })
                        }
                        return@forEach
                    }
                    item(key = "appset:${set.id}") {
                        Column {
                            AppSetHeader(
                                name = set.name, packageCount = ids.size, selectedCount = selectedCount,
                                expanded = expanded, enabled = isOnline,
                                onToggleExpanded = {
                                    expandedAppSets = if (set.id in expandedAppSets) expandedAppSets - set.id
                                        else expandedAppSets + set.id
                                },
                                onToggleSelection = { selectPackages(ids, selectedCount != ids.size, set) }
                            )
                            AppSetContents(expanded = expanded) {
                                matches.forEachIndexed { index, pkg -> key(pkg.id) {
                                    ProjectPackageCard(pkg, deviceStatuses[pkg.id] ?: RegistryDeviceStatus(false),
                                        isSelectedInAppSet(current, pkg.id, set.id),
                                        onOpen = { openPackage(pkg.id) },
                                        keepAosp = pkg.id in current.keepAospCounterparts,
                                        stockRemovals = pkg.stockAppRemovals(current, registry?.release),
                                        onKeepAospChange = { keepAospCounterpart(pkg.id, it, set.id) },
                                        onSelected = { selectPackages(setOf(pkg.id), it, set) }, embedded = true)
                                    if (index < matches.lastIndex) HorizontalDivider(
                                        Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                                } }

                            }
                        }
                    }

                }

            }
        }
        }
    }
    confirmEliteResetRemaining?.let { remaining ->
        val newLimit = eliteWindowLimit(remaining)
        AlertDialog(
            onDismissRequest = { confirmEliteResetRemaining = null },
            title = { Text("Reset build window?") },
            text = { Text("You have $remaining builds remaining. Your new six-hour window will " +
                "start with $newLimit builds ($remaining remaining + 6 Elite builds). " +
                "You cannot reset it again for six hours.") },
            confirmButton = { TextButton(onClick = {
                confirmEliteResetRemaining = null
                val username = GithubPrefs.username
                resettingEliteQuota = true
                scope.launch {
                    try {
                        check(GithubPrefs.token.isNotBlank() &&
                            GithubPrefs.username.equals(username, ignoreCase = true)) {
                            "GitHub sign-in changed; please try again"
                        }
                        BuildQuotaRepository(context).resetForElite(username, remaining)
                        quotaClock = System.currentTimeMillis()
                        Toast.makeText(context, "$newLimit builds available in the new window",
                            Toast.LENGTH_SHORT).show()
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        quotaClock = System.currentTimeMillis()
                        Toast.makeText(context, error.message ?: "Could not reset the build window",
                            Toast.LENGTH_LONG).show()
                    } finally {
                        resettingEliteQuota = false
                    }
                }
            }) { Text("Reset window") } },
            dismissButton = { TextButton(onClick = { confirmEliteResetRemaining = null }) { Text("Cancel") } }
        )
    }
    result?.let { (failed, message) -> AlertDialog({ result = null }, title = { Text(if (failed) "Build failed" else "Build complete") },
        text = { Text(message) }, confirmButton = { TextButton({ result = null }) { Text("OK") } }) }
}

@Composable
internal fun ProjectPackageCard(pkg: CatalogPackage, device: RegistryDeviceStatus, selected: Boolean,
    onOpen: () -> Unit, onSelected: (Boolean) -> Unit, keepAosp: Boolean,
    onKeepAospChange: (Boolean) -> Unit, modifier: Modifier = Modifier, readOnly: Boolean = false,
    embedded: Boolean = false, stockRemovals: List<String> = emptyList()) {
    var menuOpen by remember(pkg.id) { mutableStateOf(false) }
    var confirmKeepStock by remember(pkg.id, stockRemovals, selected) { mutableStateOf<Boolean?>(null) }
    var pressPosition by remember(pkg.id) { mutableStateOf(Offset.Zero) }
    Box(modifier.fillMaxWidth()) {
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(if (embedded) 0.dp else 16.dp),
        elevation = if (embedded) 0.dp else 1.dp, glass = !embedded,
        color = if (embedded && DisplayPrefs.useLiquidGlass) androidx.compose.ui.graphics.Color.Transparent
            else if (embedded) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainer) {
        Box(Modifier.fillMaxWidth()) {
            ProjectPackageRow(pkg, device, selected, onSelected = onSelected,
                onPressPosition = { pressPosition = it }, onLongPress = { menuOpen = true }, readOnly = readOnly)
            if (selected && !readOnly) Box(Modifier.matchParentSize()) {
                Box(Modifier.align(Alignment.CenterStart).width(3.dp).fillMaxHeight(.65f)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
            }
            if (selected && keepAosp && stockRemovals.isNotEmpty()) {
                Box(Modifier.matchParentSize()) {
                    Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(4.dp)
                        .background(MaterialTheme.colorScheme.error))
                }
            }
        }
    }
    Box(Modifier.offset { IntOffset(pressPosition.x.roundToInt(), pressPosition.y.roundToInt()) }.size(1.dp)) {
    com.nikgapps.app.presentation.ui.component.GlassDropdownMenu(
        expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
        if (!readOnly && stockRemovals.isNotEmpty()) {
            DropdownMenuItem(
                text = { Text(if (keepAosp) "Delete Stock app" else "Keep Stock app") },
                leadingIcon = { Icon(if (keepAosp) Icons.Default.DeleteOutline else Icons.Default.Shield, null) },
                onClick = { menuOpen = false; confirmKeepStock = !keepAosp }
            )
        }
        DropdownMenuItem(text = { Text("Show info") },
            leadingIcon = { Icon(AppIcons.Info, null) },
            onClick = { menuOpen = false; onOpen() })
    }
    }
    }
    confirmKeepStock?.let { keep ->
        StockAppRemovalDialog(packageName = pkg.name, targets = stockRemovals, keep = keep,
            selectOnConfirm = !selected,
            onDismiss = { confirmKeepStock = null },
            onConfirm = { confirmKeepStock = null; onKeepAospChange(keep) })
    }
}

@Composable
private fun RegistryAppRow(pkg: CatalogPackage, source: AppSource, device: RegistryDeviceStatus, selected: Boolean,
    channel: String, memberAppSets: List<CatalogAppSet>, selectedAppSetId: String?, expanded: Boolean,
    onExpand: () -> Unit,
    onSelected: (Boolean) -> Unit, onSource: (AppSource) -> Unit, onAppSet: (CatalogAppSet) -> Unit,
    onChannel: (ReleaseChannel) -> Unit) {
    val enabled = source == AppSource.GITLAB || device.installed
    val catalogVersion = pkg.channels[channel]?.let(pkg.versions::get) ?: pkg.versions.values.firstOrNull()
    val deviceIsNewer = device.versionCode != null && catalogVersion != null && device.versionCode > catalogVersion.versionCode
    val availableChannels = ReleaseChannel.entries.filter { it.wireName in pkg.channels }
    val selectedChannel = availableChannels.firstOrNull { it.wireName == channel } ?: availableChannels.firstOrNull()
    val nextChannel = selectedChannel?.takeIf { availableChannels.size > 1 }
        ?.let { availableChannels[(availableChannels.indexOf(it) + 1) % availableChannels.size] }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onExpand), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(14.dp), color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.size(48.dp)) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Android, null) } }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(pkg.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(catalogVersion?.packageName ?: pkg.id, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Checkbox(selected, onSelected, enabled = enabled)
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                if (expanded) "Collapse ${pkg.name}" else "Configure ${pkg.name}")
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                catalogVersion?.let { version ->
                    val payloadSize = version.install?.payloadSize
                        ?: version.files.sumOf { it.size }
                    val fileSummary = version.files.groupingBy { it.type }.eachCount().entries
                        .sortedBy { it.key }.joinToString(" · ") { "${it.value} ${it.key}" }
                    Text("Package details", style = MaterialTheme.typography.labelLarge)
                    Text(buildString {
                        append("Version ${version.versionName} (${version.versionCode})")
                        append(" · API ${version.android.minApi ?: "any"}–${version.android.maxApi ?: "current"}")
                        append(" · ${payloadSize / 1_048_576.0f} MiB")
                    }, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (fileSummary.isNotBlank()) Text(fileSummary, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Installs to ${version.defaultPartition}; ${version.files.size} verified files",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                Text("Package source", style = MaterialTheme.typography.labelLarge)
                Text("Select which version should be placed in the flashable ZIP.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SourceTile(title = "Catalog", version = catalogVersion?.versionName, icon = Icons.Default.CloudDownload,
                        selected = source == AppSource.GITLAB, enabled = true, modifier = Modifier.weight(1f),
                        supportingText = if (deviceIsNewer && source == AppSource.GITLAB) "Newer version on device" else null) {
                        onSource(AppSource.GITLAB)
                    }
                    SourceTile(title = "Device", version = device.versionName, icon = Icons.Default.PhoneAndroid,
                        selected = source == AppSource.DEVICE, enabled = device.installed, modifier = Modifier.weight(1f),
                        supportingText = if (device.installed) null else "Not installed") {
                        onSource(AppSource.DEVICE)
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("AppSet", style = MaterialTheme.typography.labelLarge)
                        Text("Highlighted AppSet owns this package", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            memberAppSets.forEach { appSet ->
                                FilterChip(selected = appSet.id == selectedAppSetId,
                                    onClick = { onAppSet(appSet) }, label = { Text(appSet.name) },
                                    leadingIcon = if (appSet.id == selectedAppSetId) {{
                                        Icon(Icons.Default.Check, null, Modifier.size(18.dp))
                                    }} else null)
                            }
                        }
                    }
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Release channel", style = MaterialTheme.typography.labelLarge)
                        FilledTonalButton(onClick = { nextChannel?.let(onChannel) }, enabled = nextChannel != null,
                            modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp)) {
                            Icon(Icons.Default.Sync, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(selectedChannel?.wireName?.replaceFirstChar { it.uppercase() } ?: "Unavailable",
                                maxLines = 1)
                        }
                        if (availableChannels.size > 1) Text("Tap to switch channel", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceTile(title: String, version: String?, icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean, enabled: Boolean, modifier: Modifier = Modifier, supportingText: String? = null,
    onClick: () -> Unit) {
    Card(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 112.dp),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(2.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(20.dp))
                Spacer(Modifier.weight(1f))
                if (selected) Icon(Icons.Default.CheckCircle, "Selected source", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(version?.let { "v$it" } ?: "Version unavailable", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            supportingText?.let { Text(it, style = MaterialTheme.typography.labelSmall,
                color = if (enabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun ProjectPackageRow(pkg: CatalogPackage, device: RegistryDeviceStatus,
    selected: Boolean, onSelected: (Boolean) -> Unit, onPressPosition: (Offset) -> Unit, onLongPress: () -> Unit,
    readOnly: Boolean = false) {
    val version = pkg.versions.values.firstOrNull()
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).pointerInput(pkg.id) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            onPressPosition(down.position)
            waitForUpOrCancellation(pass = PointerEventPass.Initial)
        }
    }.then(if (readOnly) Modifier else Modifier.combinedClickable(onClick = { onSelected(!selected) },
        onLongClick = onLongPress, onLongClickLabel = "Package options")
        .semantics { role = Role.Checkbox; toggleableState = if (selected) ToggleableState.On else ToggleableState.Off })
        .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        PackageRowContents(pkg.name, version?.packageName ?: pkg.id, device.installed, selected && !readOnly)
        if (!readOnly) {
            Spacer(Modifier.width(8.dp))
            if (selected) Icon(Icons.Default.CheckCircle, "Selected", Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.primary)
            else Spacer(Modifier.size(22.dp))
        }
    }
}

/** Shared by the real package list and density/font-scale previews. */
@Composable
internal fun RowScope.PackageRowContents(name: String, packageName: String, installed: Boolean, selected: Boolean) {
        val badgeStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp)
        val badgeLayout = rememberTextMeasurer().measure("Installed", style = badgeStyle, maxLines = 1, softWrap = false)
        val density = LocalDensity.current
        val iconHeight = with(density) { (32.dp + badgeLayout.size.height.toDp()).coerceAtLeast(44.dp) }
        Box(Modifier.width(IntrinsicSize.Max).widthIn(min = 56.dp).height(if (installed) iconHeight else 44.dp)) {
        Surface(Modifier.size(32.dp).align(if (installed) Alignment.TopCenter else Alignment.Center), shape = RoundedCornerShape(10.dp),
            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest) {
            Box(contentAlignment = Alignment.Center) {
                com.nikgapps.app.presentation.ui.component.PackageIcon(packageName, Modifier.size(28.dp))
            }
        }
        if (installed) Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
            Text("Installed", Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                style = badgeStyle, maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(packageName, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
}
