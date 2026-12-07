package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.CameraAlt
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
import com.example.data.MealLogEntity
import com.example.ui.MainViewModel
import com.example.ui.components.AppGuideDialog
import com.example.ui.components.MealLogEditorDialog
import com.example.ui.screens.ActiveInsulinScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.DiaryScreen
import com.example.ui.screens.ParametersScreen
import com.example.ui.screens.ScannerScreen
import com.example.ui.theme.GlucoPulseTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

object NavRoutes {
    const val ROUTE_SCANNER = "scanner"
    const val ROUTE_DIARY = "diary"
    const val ROUTE_IOB = "iob"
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
        route = NavRoutes.ROUTE_PARAMETERS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_parameters"
    )
)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        setContent {
            GlucoPulseTheme {
                AppContent(
                    onShareCsv = { csv -> shareCsvContent(csv) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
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
    var editingLogFromIob by remember { mutableStateOf<MealLogEntity?>(null) }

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
                            onSaveMealLog = { title, summary, carbs, units, cat, glucose, note ->
                                viewModel.saveMealLog(
                                    title = title,
                                    recognizedItemsSummary = summary,
                                    estimatedCarbsGrams = carbs,
                                    insulinUnits = units,
                                    category = cat,
                                    glucoseRaw = glucose,
                                    note = note,
                                    clearAnalysisAfterSave = true
                                )
                            },
                            onOpenParametersTab = { navigateSingleTop(NavRoutes.ROUTE_PARAMETERS) }
                        )
                    }

                    composable(NavRoutes.ROUTE_DIARY) {
                        DiaryScreen(
                            uiState = uiState,
                            onAddManualLog = { title, carbs, units, cat, glucose, note, timestampMillis ->
                                viewModel.saveMealLog(
                                    title = title,
                                    recognizedItemsSummary = "",
                                    estimatedCarbsGrams = carbs,
                                    insulinUnits = units,
                                    category = cat,
                                    glucoseRaw = glucose,
                                    note = note,
                                    timestampMillis = timestampMillis,
                                    clearAnalysisAfterSave = false
                                )
                            },
                            onUpdateMealLog = viewModel::updateMealLog,
                            onDeleteLog = viewModel::deleteLog,
                            onClearAll = viewModel::clearAllLogs,
                            onExportCsv = onShareCsv
                        )
                    }

                    composable(NavRoutes.ROUTE_IOB) {
                        ActiveInsulinScreen(
                            uiState = uiState,
                            onChangeDurationHours = viewModel::setInsulinDurationHours,
                            onEditLog = { entry -> editingLogFromIob = entry }
                        )
                    }

                    composable(NavRoutes.ROUTE_PARAMETERS) {
                        ParametersScreen(
                            uiState = uiState,
                            userEmail = userEmail,
                            onSaveParameters = viewModel::saveTherapyParameters,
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

        editingLogFromIob?.let { entry ->
            MealLogEditorDialog(
                glucoseUnit = uiState.settings.glucoseUnit,
                initialEntry = entry,
                onDismiss = { editingLogFromIob = null },
                onConfirm = { title, carbs, units, cat, glucose, note, timestampMillis ->
                    viewModel.updateMealLog(entry, title, carbs, units, cat, glucose, note, timestampMillis)
                    editingLogFromIob = null
                }
            )
        }
    }
}
