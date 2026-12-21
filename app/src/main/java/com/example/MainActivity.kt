package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ai.ImageBitmapHelper
import com.example.ai.configureAppCheck
import com.example.auth.GoogleAuthHelper
import com.example.data.BackupManager
import com.example.data.GlucoPulseBackupPayload
import com.example.data.MealLogEntity
import com.example.notifications.ReminderScheduler
import com.example.ui.MainViewModel
import com.example.ui.components.AppGuideDialog
import com.example.ui.components.ConfirmBackupRestoreDialog
import com.example.ui.components.MealLogEditorDialog
import com.example.ui.components.QuickHypoDialog
import com.example.ui.screens.ActiveInsulinScreen
import com.example.ui.screens.AdviceScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.DiaryScreen
import com.example.ui.screens.ParametersScreen
import com.example.ui.screens.ScannerScreen
import com.example.ui.theme.GlucoPulseTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object NavRoutes {
    const val ROUTE_SCANNER = "scanner"
    const val ROUTE_DIARY = "diary"
    const val ROUTE_IOB = "iob"
    const val ROUTE_ADVICE = "advice"
    const val ROUTE_PARAMETERS = "parameters"
}

private data class NavDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val appDestinations = listOf(
    NavDestination(
        route = NavRoutes.ROUTE_SCANNER,
        labelRes = R.string.nav_scanner,
        selectedIcon = Icons.Filled.CameraAlt,
        unselectedIcon = Icons.Outlined.CameraAlt,
        testTag = "nav_scanner"
    ),
    NavDestination(
        route = NavRoutes.ROUTE_DIARY,
        labelRes = R.string.nav_diary,
        selectedIcon = Icons.Filled.Book,
        unselectedIcon = Icons.Outlined.Book,
        testTag = "nav_diary"
    ),
    NavDestination(
        route = NavRoutes.ROUTE_IOB,
        labelRes = R.string.nav_iob,
        selectedIcon = Icons.Filled.Medication,
        unselectedIcon = Icons.Outlined.Medication,
        testTag = "nav_iob"
    ),
    NavDestination(
        route = NavRoutes.ROUTE_ADVICE,
        labelRes = R.string.nav_advice,
        selectedIcon = Icons.Filled.Lightbulb,
        unselectedIcon = Icons.Outlined.Lightbulb,
        testTag = "nav_advice"
    ),
    NavDestination(
        route = NavRoutes.ROUTE_PARAMETERS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_parameters"
    )
)

class MainActivity : ComponentActivity() {

    private val openDiaryTrigger = mutableStateOf(false)
    private val openAdviceTrigger = mutableStateOf(false)
    private val openSettingsTrigger = mutableStateOf(false)
    private val openHypoDialogTrigger = mutableStateOf(false)
    private val deepLinkGlucose2hCloudId = mutableStateOf<String?>(null)
    private val deepLinkHypoRecheckCloudId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        consumeNotificationExtras(intent)
        enableEdgeToEdge()

        setContent {
            GlucoPulseTheme {
                AppContent(
                    openDiaryRequested = openDiaryTrigger.value,
                    openAdviceRequested = openAdviceTrigger.value,
                    openSettingsRequested = openSettingsTrigger.value,
                    openHypoDialogRequested = openHypoDialogTrigger.value,
                    deepLinkGlucose2hCloudId = deepLinkGlucose2hCloudId.value,
                    deepLinkHypoRecheckCloudId = deepLinkHypoRecheckCloudId.value,
                    onConsumeOpenDiary = { openDiaryTrigger.value = false },
                    onConsumeOpenAdvice = { openAdviceTrigger.value = false },
                    onConsumeOpenSettings = { openSettingsTrigger.value = false },
                    onConsumeOpenHypoDialog = { openHypoDialogTrigger.value = false },
                    onConsumeDeepLinkGlucose2h = { deepLinkGlucose2hCloudId.value = null },
                    onConsumeDeepLinkHypoRecheck = { deepLinkHypoRecheckCloudId.value = null },
                    onShareCsv = { csv -> shareCsvContent(csv) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
        consumeNotificationExtras(intent)
    }

    private fun consumeNotificationExtras(intent: Intent?) {
        if (intent == null) return
        val openDiary = intent.getBooleanExtra(ReminderScheduler.EXTRA_OPEN_DIARY, false)
        val openAdvice = intent.getBooleanExtra(ReminderScheduler.EXTRA_OPEN_ADVICE, false)
        val openSettings = intent.getBooleanExtra(ReminderScheduler.EXTRA_OPEN_SETTINGS, false)
        val openHypo = intent.getBooleanExtra(com.example.widget.WidgetSummaryFormatter.EXTRA_OPEN_HYPO_DIALOG, false)
        val cloudId = intent.getStringExtra(ReminderScheduler.EXTRA_OPEN_GLUCOSE_2H_CLOUD_ID)
        val hypoCloudId = intent.getStringExtra(ReminderScheduler.EXTRA_OPEN_HYPO_RECHECK_CLOUD_ID)
        if (openAdvice) {
            openAdviceTrigger.value = true
            intent.removeExtra(ReminderScheduler.EXTRA_OPEN_ADVICE)
        }
        if (openSettings) {
            openSettingsTrigger.value = true
            intent.removeExtra(ReminderScheduler.EXTRA_OPEN_SETTINGS)
        }
        if (openHypo) {
            openHypoDialogTrigger.value = true
            intent.removeExtra(com.example.widget.WidgetSummaryFormatter.EXTRA_OPEN_HYPO_DIALOG)
        }
        if (openDiary || !cloudId.isNullOrBlank() || !hypoCloudId.isNullOrBlank()) {
            openDiaryTrigger.value = true
            if (!cloudId.isNullOrBlank()) {
                deepLinkGlucose2hCloudId.value = cloudId
            }
            if (!hypoCloudId.isNullOrBlank()) {
                deepLinkHypoRecheckCloudId.value = hypoCloudId
            }
            intent.removeExtra(ReminderScheduler.EXTRA_OPEN_DIARY)
            intent.removeExtra(ReminderScheduler.EXTRA_OPEN_GLUCOSE_2H_CLOUD_ID)
            intent.removeExtra(ReminderScheduler.EXTRA_OPEN_HYPO_RECHECK_CLOUD_ID)
        }
    }

    private fun shareCsvContent(csv: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_SUBJECT, "GlucoPulse Diario Pasti")
            putExtra(Intent.EXTRA_TEXT, csv)
        }
        startActivity(Intent.createChooser(intent, "Esporta diario"))
    }
}

@Composable
private fun AppContent(
    openDiaryRequested: Boolean,
    openAdviceRequested: Boolean,
    openSettingsRequested: Boolean,
    openHypoDialogRequested: Boolean,
    deepLinkGlucose2hCloudId: String?,
    deepLinkHypoRecheckCloudId: String?,
    onConsumeOpenDiary: () -> Unit,
    onConsumeOpenAdvice: () -> Unit,
    onConsumeOpenSettings: () -> Unit,
    onConsumeOpenHypoDialog: () -> Unit,
    onConsumeDeepLinkGlucose2h: () -> Unit,
    onConsumeDeepLinkHypoRecheck: () -> Unit,
    onShareCsv: (String) -> Unit
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            onAuthSuccess = { currentUser = Firebase.auth.currentUser }
        )
    } else {
        val uid = user.uid
        key(uid) {
            val viewModel: MainViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) as GlucoPulseApplication
                        MainViewModel(
                            appContext = app,
                            repository = app.repository,
                            currentUserId = uid
                        )
                    }
                }
            )
            GlucoPulseAppRoot(
                viewModel = viewModel,
                userEmail = user.email,
                openDiaryRequested = openDiaryRequested,
                openAdviceRequested = openAdviceRequested,
                openSettingsRequested = openSettingsRequested,
                openHypoDialogRequested = openHypoDialogRequested,
                deepLinkGlucose2hCloudId = deepLinkGlucose2hCloudId,
                deepLinkHypoRecheckCloudId = deepLinkHypoRecheckCloudId,
                onConsumeOpenDiary = onConsumeOpenDiary,
                onConsumeOpenAdvice = onConsumeOpenAdvice,
                onConsumeOpenSettings = onConsumeOpenSettings,
                onConsumeOpenHypoDialog = onConsumeOpenHypoDialog,
                onConsumeDeepLinkGlucose2h = onConsumeDeepLinkGlucose2h,
                onConsumeDeepLinkHypoRecheck = onConsumeDeepLinkHypoRecheck,
                onShareCsv = onShareCsv
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GlucoPulseAppRoot(
    viewModel: MainViewModel,
    userEmail: String?,
    openDiaryRequested: Boolean,
    openAdviceRequested: Boolean,
    openSettingsRequested: Boolean,
    openHypoDialogRequested: Boolean,
    deepLinkGlucose2hCloudId: String?,
    deepLinkHypoRecheckCloudId: String?,
    onConsumeOpenDiary: () -> Unit,
    onConsumeOpenAdvice: () -> Unit,
    onConsumeOpenSettings: () -> Unit,
    onConsumeOpenHypoDialog: () -> Unit,
    onConsumeDeepLinkGlucose2h: () -> Unit,
    onConsumeDeepLinkHypoRecheck: () -> Unit,
    onShareCsv: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: NavRoutes.ROUTE_SCANNER
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var showGuideDialog by remember { mutableStateOf(false) }
    var showHypoDialog by remember { mutableStateOf(false) }
    var editingLogFromIob by remember { mutableStateOf<MealLogEntity?>(null) }
    var pendingBackupImport by remember { mutableStateOf<GlucoPulseBackupPayload?>(null) }
    var openDiaryStatsRequested by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            viewModel.showMessage("Notifiche disattivate: potrai comunque gestire i promemoria dal Diario.")
        }
    }

    val requestNotificationPermissionIfNeeded: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = viewModel.buildBackupJson()
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                            out.flush()
                        } ?: error("Impossibile aprire il file di destinazione.")
                    }
                }
                res.onSuccess {
                    viewModel.showMessage("Backup JSON esportato correttamente.")
                }.onFailure { err ->
                    viewModel.showMessage(err.localizedMessage ?: "Errore durante l'esportazione del backup.")
                }
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val readRes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                            it.readText()
                        } ?: error("Impossibile leggere il file selezionato.")
                    }
                }
                readRes.onSuccess { raw ->
                    BackupManager.parseAndValidateBackup(raw)
                        .onSuccess { payload -> pendingBackupImport = payload }
                        .onFailure { err ->
                            viewModel.showMessage(err.localizedMessage ?: "File di backup non valido.")
                        }
                }.onFailure { err ->
                    viewModel.showMessage(err.localizedMessage ?: "Errore lettura file di backup.")
                }
            }
        }
    }

    var pendingOpenGuideAfterFolderGrant by remember { mutableStateOf(true) }

    val openDownloadTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.onLibreViewFolderSelected(
                uri = treeUri,
                openGuideAfterGrant = pendingOpenGuideAfterFolderGrant
            )
        } else {
            viewModel.onLibreViewFolderSelected(uri = null, openGuideAfterGrant = false)
        }
    }

    val launchDownloadFolderPicker: (Boolean) -> Unit = { openGuideAfter ->
        pendingOpenGuideAfterFolderGrant = openGuideAfter
        openDownloadTreeLauncher.launch(com.example.data.LibreViewDownloadHelper.initialDownloadTreeUriHint())
    }

    val importSensorLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var fileName = "file_sensore.csv"
            var fileSize = 0L
            var lastModified = 0L
            runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(
                        android.provider.OpenableColumns.DISPLAY_NAME,
                        android.provider.OpenableColumns.SIZE
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) fileName = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: fileName
                        val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) fileSize = cursor.getLong(sizeIdx)
                    }
                }
            }
            runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) {
                        lastModified = cursor.getLong(0)
                    }
                }
            }
            val meta = if (fileSize > 0L && lastModified > 0L) {
                com.example.data.DiscoveredCsvCandidate(
                    uriString = uri.toString(),
                    displayName = fileName,
                    sizeBytes = fileSize,
                    lastModifiedMillis = lastModified
                )
            } else null
            viewModel.startSensorImportPreview(uri = uri, fileName = fileName, candidateMetadata = meta)
        }
    }

    val openManualSensorPicker: () -> Unit = {
        importSensorLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "application/json", "text/plain"))
    }

    val openLibreViewBrowser: () -> Unit = {
        val url = viewModel.onOpenLibreViewInBrowser()
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            viewModel.showMessage("Impossibile aprire il browser per LibreView.")
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val capturedUri = pendingCameraUri
        pendingCameraUri = null
        if (success && capturedUri != null) {
            viewModel.onPhotoSelected(capturedUri, fromCamera = true)
        }
    }

    val launchCameraCapture: () -> Unit = {
        runCatching {
            val photoFile = ImageBitmapHelper.createTempPhotoFile(context)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                photoFile
            )
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        }.onFailure {
            pendingCameraUri = null
            viewModel.showMessage("Fotocamera non disponibile su questo dispositivo.")
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            viewModel.showMessage("Permesso fotocamera negato. Puoi comunque usare la Galleria o descrivere il pasto.")
        }
    }

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.onPhotoSelected(uri, fromCamera = false)
        }
    }

    val requestCameraAndCapture: () -> Unit = {
        val hasCameraPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasCameraPermission) {
            launchCameraCapture()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val openPhotoPicker: () -> Unit = {
        pickPhotoLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onAppResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    val navigateSingleTop: (String) -> Unit = { route ->
        if (currentRoute != route) {
            navController.navigate(route) {
                popUpTo(NavRoutes.ROUTE_SCANNER) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    LaunchedEffect(openDiaryRequested) {
        if (openDiaryRequested) {
            navigateSingleTop(NavRoutes.ROUTE_DIARY)
            onConsumeOpenDiary()
        }
    }

    LaunchedEffect(openAdviceRequested) {
        if (openAdviceRequested) {
            navigateSingleTop(NavRoutes.ROUTE_ADVICE)
            onConsumeOpenAdvice()
        }
    }

    LaunchedEffect(openSettingsRequested) {
        if (openSettingsRequested) {
            navigateSingleTop(NavRoutes.ROUTE_PARAMETERS)
            onConsumeOpenSettings()
        }
    }

    LaunchedEffect(openHypoDialogRequested) {
        if (openHypoDialogRequested) {
            showHypoDialog = true
            onConsumeOpenHypoDialog()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(id = R.string.app_name),
                            fontWeight = FontWeight.Bold
                        )
                    },
                    actions = {
                        androidx.compose.material3.FilledTonalButton(
                            onClick = { showHypoDialog = true },
                            colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                containerColor = com.example.ui.theme.LocalGlucoseColors.current.lowContainer,
                                contentColor = com.example.ui.theme.LocalGlucoseColors.current.low
                            ),
                            modifier = Modifier.testTag("quick_hypo_topbar_btn")
                        ) {
                            Text("Sono in ipo", fontWeight = FontWeight.Bold)
                        }
                        IconButton(
                            onClick = { showGuideDialog = true },
                            modifier = Modifier.testTag("help_guide_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                                contentDescription = stringResource(id = R.string.guide_button_cd)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar {
                        appDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val label = stringResource(id = dest.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateSingleTop(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail {
                        appDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val label = stringResource(id = dest.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateSingleTop(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = NavRoutes.ROUTE_SCANNER,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(NavRoutes.ROUTE_SCANNER) {
                        ScannerScreen(
                            uiState = uiState,
                            onTakePhotoClick = requestCameraAndCapture,
                            onPickPhotoClick = openPhotoPicker,
                            onClearPhoto = viewModel::clearSelectedPhoto,
                            onAnalyzeMeal = viewModel::analyzeMeal,
                            onSaveAnalyzedMealLog = viewModel::saveAnalyzedMealLog,
                            onSaveCustomPreset = viewModel::addCustomExtendedPreset,
                            onRequestNotificationPermission = requestNotificationPermissionIfNeeded,
                            onOpenExactAlarmSettings = { ReminderScheduler.openExactAlarmSettings(context) },
                            onCalculateManualMeal = viewModel::calculateManualMealEstimate,
                            onOpenParametersTab = { navigateSingleTop(NavRoutes.ROUTE_PARAMETERS) }
                        )
                    }

                    composable(NavRoutes.ROUTE_DIARY) {
                        DiaryScreen(
                            uiState = uiState,
                            deepLinkGlucose2hCloudId = deepLinkGlucose2hCloudId,
                            onConsumeDeepLinkGlucose2h = onConsumeDeepLinkGlucose2h,
                            deepLinkHypoRecheckCloudId = deepLinkHypoRecheckCloudId,
                            onConsumeDeepLinkHypoRecheck = onConsumeDeepLinkHypoRecheck,
                            onAddManualLog = { title, carbs, units, cat, glucose, note, timestampMillis, structuredNotes, ketonesMmolL, illnessDetails ->
                                viewModel.saveMealLog(
                                    title = title,
                                    recognizedItemsSummary = "",
                                    estimatedCarbsGrams = carbs,
                                    insulinUnits = units,
                                    category = cat,
                                    glucoseRaw = glucose,
                                    note = note,
                                    timestampMillis = timestampMillis,
                                    clearAnalysisAfterSave = false,
                                    structuredNotes = structuredNotes,
                                    ketonesMmolL = ketonesMmolL,
                                    illnessDetails = illnessDetails
                                )
                            },
                            onUpdateMealLog = viewModel::updateMealLog,
                            onSecondPartAction = viewModel::recordSecondPartOutcome,
                            onRecordGlucose2h = viewModel::recordPostMealGlucose2h,
                            onRecordHypoRecheck = viewModel::recordHypoRecheckGlucose,
                            onDeleteLog = viewModel::deleteLog,
                            onClearAll = viewModel::clearAllLogs,
                            onExportCsv = onShareCsv,
                            openStatsRequested = openDiaryStatsRequested,
                            onConsumeOpenStats = { openDiaryStatsRequested = false }
                        )
                    }

                    composable(NavRoutes.ROUTE_IOB) {
                        ActiveInsulinScreen(
                            uiState = uiState,
                            onChangeDurationHours = viewModel::setInsulinDurationHours,
                            onEditLog = { entry -> editingLogFromIob = entry }
                        )
                    }

                    composable(NavRoutes.ROUTE_ADVICE) {
                        AdviceScreen(
                            uiState = uiState,
                            onJumpToStats = {
                                openDiaryStatsRequested = true
                                navigateSingleTop(NavRoutes.ROUTE_DIARY)
                            },
                            onToggleFavoriteCard = viewModel::toggleFavoriteAdviceCard,
                            onSetContextualAlertsEnabled = viewModel::setAdviceContextualAlertsEnabled,
                            onToggleMutedCategory = viewModel::toggleMutedAdviceCategory
                        )
                    }

                    composable(NavRoutes.ROUTE_PARAMETERS) {
                        ParametersScreen(
                            uiState = uiState,
                            userEmail = userEmail,
                            onSaveParameters = viewModel::saveTherapyParameters,
                            onSaveSafetyAndMode = viewModel::saveSafetyAndModePreferences,
                            onAddCustomPreset = viewModel::addCustomExtendedPreset,
                            onDeleteCustomPreset = viewModel::deleteCustomExtendedPreset,
                            onSaveFavoriteMeal = viewModel::saveFavoriteMeal,
                            onDeleteFavoriteMeal = viewModel::deleteFavoriteMeal,
                            onExportBackupClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                exportBackupLauncher.launch("glucopulse_backup_$stamp.json")
                            },
                            onImportBackupClick = {
                                importBackupLauncher.launch(arrayOf("application/json", "text/plain"))
                            },
                            onRunAutoBackupNowClick = viewModel::runAutoBackupNow,
                            onRestoreLastAutoBackupClick = {
                                scope.launch {
                                    viewModel.loadLastAutoBackupPayload()
                                        .onSuccess { payload -> pendingBackupImport = payload }
                                        .onFailure { err ->
                                            viewModel.showMessage(err.localizedMessage ?: "Copia automatica non valida.")
                                        }
                                }
                            },
                            onExportPdfReportClick = { periodDays ->
                                scope.launch {
                                    viewModel.generatePdfReport(periodDays)
                                        .onSuccess { pdfFile ->
                                            val uri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                pdfFile
                                            )
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/pdf"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                putExtra(Intent.EXTRA_SUBJECT, "GlucoPulse Report Diabetologo ($periodDays gg)")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(shareIntent, "Condividi report PDF"))
                                        }
                                        .onFailure { err ->
                                            viewModel.showMessage(err.localizedMessage ?: "Errore generazione PDF.")
                                        }
                                }
                            },
                            onLibreViewDownloadClick = viewModel::onLibreViewDownloadClicked,
                            onChangeLibreViewFolderClick = { launchDownloadFolderPicker(false) },
                            onRevokeLibreViewFolderClick = {
                                viewModel.onRevokeLibreViewFolderPermission { treeUri ->
                                    context.contentResolver.releasePersistableUriPermission(
                                        treeUri,
                                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    )
                                }
                            },
                            onImportSensorFileClick = openManualSensorPicker,
                            onClearSensorDataClick = viewModel::clearSensorReadings,
                            onSaveDeviceReminderConfig = viewModel::saveDeviceReminderConfig,
                            onMarkSensorReplacedNow = viewModel::markSensorReplacedNow,
                            onMarkSiteReplacedNow = viewModel::markSiteReplacedNow,
                            onSaveEmergencyCard = viewModel::saveEmergencyCardData,
                            onRequestNotificationPermission = requestNotificationPermissionIfNeeded,
                            onSignOutClick = {
                                GoogleAuthHelper.signOut(
                                    credentialManager = credentialManager,
                                    scope = scope
                                )
                            }
                        )
                    }
                }
            }
        }

        if (showGuideDialog) {
            AppGuideDialog(onDismiss = { showGuideDialog = false })
        }

        if (showHypoDialog) {
            QuickHypoDialog(
                glucoseUnit = uiState.settings.glucoseUnit,
                onConfirm = { glucoseRaw, food, carbs, recheck15m ->
                    if (recheck15m) requestNotificationPermissionIfNeeded()
                    viewModel.saveHypoEvent(glucoseRaw, food, carbs, recheck15m)
                    showHypoDialog = false
                },
                onDismiss = { showHypoDialog = false }
            )
        }

        pendingBackupImport?.let { payload ->
            ConfirmBackupRestoreDialog(
                backup = payload,
                currentDiaryCount = uiState.mealLogs.size,
                onConfirm = {
                    viewModel.restoreBackup(payload)
                    pendingBackupImport = null
                },
                onDismiss = { pendingBackupImport = null }
            )
        }

        when (val importState = uiState.sensorImportState) {
            is com.example.ui.SensorImportUiState.Scanning -> {
                com.example.ui.components.SensorImportProgressDialog(
                    title = "Analisi file sensore",
                    linesRead = importState.linesRead,
                    onCancel = viewModel::cancelSensorImport
                )
            }
            is com.example.ui.SensorImportUiState.Importing -> {
                com.example.ui.components.SensorImportProgressDialog(
                    title = "Importazione letture",
                    linesRead = importState.linesRead,
                    onCancel = viewModel::cancelSensorImport
                )
            }
            is com.example.ui.SensorImportUiState.PreviewReady -> {
                com.example.ui.components.SensorImportPreviewDialog(
                    fileName = importState.fileName,
                    preview = importState.preview,
                    selectedPeriod = importState.selectedPeriod,
                    selectedLimit = importState.selectedLimit,
                    selectedEventTypes = importState.selectedEventTypes,
                    onSelectPeriod = viewModel::updateSensorImportPeriod,
                    onSelectLimit = viewModel::updateSensorImportLimit,
                    onToggleEventType = viewModel::toggleSensorImportEventType,
                    onConfirmImport = viewModel::confirmSensorImport,
                    onCancel = viewModel::dismissSensorImportDialog
                )
            }
            is com.example.ui.SensorImportUiState.Error -> {
                com.example.ui.components.SensorImportErrorDialog(
                    diagnostics = importState.diagnostics,
                    onDismiss = viewModel::dismissSensorImportDialog
                )
            }
            com.example.ui.SensorImportUiState.Idle -> Unit
        }

        when (val lvState = uiState.libreViewFlowState) {
            is com.example.ui.LibreViewFlowUiState.ExplainFolderPermission -> {
                com.example.ui.components.LibreViewFolderPermissionDialog(
                    onGrantFolderClick = { launchDownloadFolderPicker(lvState.openGuideAfterGrant) },
                    onManualPickerClick = {
                        viewModel.dismissLibreViewFlow()
                        openManualSensorPicker()
                    },
                    onDismiss = viewModel::dismissLibreViewFlow
                )
            }
            com.example.ui.LibreViewFlowUiState.GuidedSteps -> {
                com.example.ui.components.LibreViewGuidedFlowDialog(
                    folderLabel = uiState.libreViewFolderLabel,
                    onOpenBrowserClick = openLibreViewBrowser,
                    onChangeFolderClick = { launchDownloadFolderPicker(true) },
                    onManualPickerClick = {
                        viewModel.dismissLibreViewFlow()
                        openManualSensorPicker()
                    },
                    onDismiss = viewModel::dismissLibreViewFlow
                )
            }
            com.example.ui.LibreViewFlowUiState.ScanningFolder -> {
                com.example.ui.components.LibreViewScanningFolderDialog(
                    onCancel = viewModel::cancelLibreViewScan
                )
            }
            com.example.ui.LibreViewFlowUiState.NoNewCsvFound -> {
                com.example.ui.components.LibreViewNoCsvFoundDialog(
                    folderLabel = uiState.libreViewFolderLabel,
                    onRecheckClick = viewModel::onRecheckLibreViewFolder,
                    onManualPickerClick = {
                        viewModel.dismissLibreViewFlow()
                        openManualSensorPicker()
                    },
                    onReopenLibreViewClick = openLibreViewBrowser,
                    onDismiss = viewModel::dismissLibreViewFlow
                )
            }
            is com.example.ui.LibreViewFlowUiState.MultipleCandidatesFound -> {
                com.example.ui.components.LibreViewMultipleCandidatesDialog(
                    candidates = lvState.candidates,
                    onSelectCandidate = viewModel::onSelectLibreViewCandidate,
                    onManualPickerClick = {
                        viewModel.dismissLibreViewFlow()
                        openManualSensorPicker()
                    },
                    onDismiss = viewModel::dismissLibreViewFlow
                )
            }
            is com.example.ui.LibreViewFlowUiState.AlreadyImportedNotice -> {
                com.example.ui.components.LibreViewAlreadyImportedDialog(
                    candidate = lvState.candidate,
                    onPreviewAnywayClick = viewModel::onSelectLibreViewCandidate,
                    onManualPickerClick = {
                        viewModel.dismissLibreViewFlow()
                        openManualSensorPicker()
                    },
                    onDismiss = viewModel::dismissLibreViewFlow
                )
            }
            com.example.ui.LibreViewFlowUiState.PermissionRevokedOrDenied -> {
                com.example.ui.components.LibreViewPermissionRevokedDialog(
                    onGrantFolderClick = { launchDownloadFolderPicker(true) },
                    onManualPickerClick = {
                        viewModel.dismissLibreViewFlow()
                        openManualSensorPicker()
                    },
                    onDismiss = viewModel::dismissLibreViewFlow
                )
            }
            com.example.ui.LibreViewFlowUiState.Idle -> Unit
        }

        editingLogFromIob?.let { entry ->
            MealLogEditorDialog(
                glucoseUnit = uiState.settings.glucoseUnit,
                initialEntry = entry,
                onDismiss = { editingLogFromIob = null },
                onConfirm = { title, carbs, units, cat, glucose, note, timestampMillis, post2hRaw, structuredNotes, ketonesMmolL, illnessDetails ->
                    viewModel.updateMealLog(
                        originalEntry = entry,
                        title = title,
                        carbsGrams = carbs,
                        insulinUnits = units,
                        category = cat,
                        glucoseRaw = glucose,
                        note = note,
                        timestampMillis = timestampMillis,
                        postMealGlucose2hRaw = post2hRaw,
                        structuredNotes = structuredNotes,
                        ketonesMmolL = ketonesMmolL,
                        illnessDetails = illnessDetails
                    )
                    editingLogFromIob = null
                }
            )
        }
    }
}
