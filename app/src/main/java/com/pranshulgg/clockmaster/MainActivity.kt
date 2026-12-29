package com.pranshulgg.clockmaster

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import java.util.Calendar
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.background
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MaterialTheme.motionScheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.pranshulgg.clockmaster.features.tracker.TrackerViewModel
import com.pranshulgg.clockmaster.features.tracker.ui.ActivityHistoryScreen
import com.pranshulgg.clockmaster.features.tracker.ui.AppUsageScreen
import com.pranshulgg.clockmaster.features.tracker.ui.BrowserUsageScreen
import com.pranshulgg.clockmaster.features.tracker.ui.ConnectivityScreen
import com.pranshulgg.clockmaster.features.tracker.ui.ReportsScreen
import com.pranshulgg.clockmaster.features.tracker.ui.SensorsScreen
import com.pranshulgg.clockmaster.features.tracker.ui.ShortFormScreen
import com.pranshulgg.clockmaster.features.tracker.ui.TrackerRoutes
import com.pranshulgg.clockmaster.features.tracker.ui.TrackerSettingsScreen
import com.pranshulgg.clockmaster.helpers.KeepScreenOnEffect
import com.pranshulgg.clockmaster.helpers.PreferencesHelper
import com.pranshulgg.clockmaster.helpers.SnackbarManager
import com.pranshulgg.clockmaster.models.AlarmViewModel
import com.pranshulgg.clockmaster.models.TimersViewModel
import com.pranshulgg.clockmaster.models.TimezoneViewModel
import com.pranshulgg.clockmaster.models.TimezoneViewModelFactory
import com.pranshulgg.clockmaster.repository.AlarmRepository
import com.pranshulgg.clockmaster.repository.TimerRepository
import com.pranshulgg.clockmaster.repository.TimersRepository
import com.pranshulgg.clockmaster.repository.TimezoneRepository
import com.pranshulgg.clockmaster.roomDB.AppDatabase
import com.pranshulgg.clockmaster.screens.AboutLibrariesScreen
import com.pranshulgg.clockmaster.screens.AboutScreen
import com.pranshulgg.clockmaster.screens.FullscreenTimerScreen
import com.pranshulgg.clockmaster.screens.HomeScreen
import com.pranshulgg.clockmaster.screens.PolicyPage
import com.pranshulgg.clockmaster.screens.PomodoroScreen
import com.pranshulgg.clockmaster.screens.SettingsPage
import com.pranshulgg.clockmaster.screens.TermsPage
import com.pranshulgg.clockmaster.screens.TimezoneSearchPage
import com.pranshulgg.clockmaster.screens.setting_screens.AlarmSettings
import com.pranshulgg.clockmaster.screens.setting_screens.AppearanceScreen
import com.pranshulgg.clockmaster.screens.setting_screens.ClockSettings
import com.pranshulgg.clockmaster.screens.setting_screens.PomodoroSettings
import com.pranshulgg.clockmaster.screens.setting_screens.ScreenSaverSettings
import com.pranshulgg.clockmaster.services.AlarmAlwaysForegroundService
import com.pranshulgg.clockmaster.ui.theme.ClockMasterTheme
import com.pranshulgg.clockmaster.utils.NavTransitions

class MainActivity : ComponentActivity() {
    @RequiresApi(Build.VERSION_CODES.O)

    @OptIn(
        ExperimentalMaterial3Api::class,
        ExperimentalMaterial3ExpressiveApi::class,
        ExperimentalAnimationApi::class
    )
    override fun onCreate(savedInstanceState: Bundle?) {
        PreferencesHelper.init(this)

        val darkTheme = PreferencesHelper.getBool("dark_theme") ?: false

        setTheme(
            if (darkTheme) R.style.Theme_ClockMaster_DarkLaunch
            else R.style.Theme_ClockMaster_LightLaunch
        )
        super.onCreate(savedInstanceState)
        HourIconManager.syncIconAndSchedule(applicationContext)
        enableEdgeToEdge()
        setContent {
            KeepScreenOnEffect(PreferencesHelper.getBool("keepScreenOn") ?: false)


            val isServiceOn = PreferencesHelper.getBool("keepServiceRunning") ?: false

            val intent =
                Intent(applicationContext, AlarmAlwaysForegroundService::class.java)

            if (isServiceOn) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    applicationContext.startForegroundService(intent)
                } else {
                    applicationContext.startService(intent)
                }
            }

            val snackbarHostState = remember { SnackbarHostState() }
            val database = AppDatabase.getDatabase(applicationContext)
            val repository = TimezoneRepository(database.timezoneDao())
            val repositoryAlarm = AlarmRepository(database.alarmDao())
            val repositoryTimers = TimersRepository(database.timerDao())
            val scope = rememberCoroutineScope()
            val timezoneviewModel: TimezoneViewModel = viewModel(
                factory = TimezoneViewModelFactory(repository)
            )
            val trackerViewModel: TrackerViewModel = viewModel()

            LaunchedEffect(Unit) {
                SnackbarManager.init(snackbarHostState, scope)
            }
            val navController = rememberNavController()
            val currentMotionScheme = motionScheme
            val motionScheme = remember(currentMotionScheme) { currentMotionScheme }

            var darkTheme by remember {
                mutableStateOf(
                    PreferencesHelper.getBool("dark_theme") ?: false
                )
            }
            var colorSeed by remember {
                mutableStateOf(
                    PreferencesHelper.getString("seedColor") ?: "0xff0000FF"
                )
            }
            var useDynamicColor by remember {
                mutableStateOf(
                    PreferencesHelper.getBool("useDynamicColors") ?: false
                )
            }
            var useExpressiveColor by remember {
                mutableStateOf(
                    PreferencesHelper.getBool("useExpressiveColor") ?: true
                )
            }

            val context = LocalContext.current;

            ClockMasterTheme(
                darkTheme = darkTheme,
                seedColor = Color(colorSeed.removePrefix("0x").toLong(16).toInt()),
                dynamicColor = useDynamicColor,
                useExpressive = useExpressiveColor
            ) {
                window.setBackgroundDrawableResource(
                    if (darkTheme) R.color.black else R.color.white
                )
                NavHost(
                    modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainer),
                    navController = navController, startDestination = "main",
                    enterTransition = {
                        NavTransitions.enter(motionScheme)
                    },
                    exitTransition = {
                        NavTransitions.exit(motionScheme)

                    },
                    popEnterTransition = {
                        NavTransitions.popEnter(motionScheme)

                    },
                    popExitTransition = {
                        NavTransitions.popExit(motionScheme)
                    }
                ) {
                    composable(
                        "main",

                        ) {
                        HomeScreen(navController, viewModelTimezone = timezoneviewModel)

                    }
                    composable(
                        "OpenSettings",

                        ) {
                        SettingsPage(navController)
                    }
                    composable(
                        "OpenAppearanceSettingsScreen",

                        ) {
                        AppearanceScreen(
                            navController,
                            context,
                            onThemeChanged = { isDark ->
                                darkTheme = isDark
                            },
                            onSeedChanged = { color ->
                                colorSeed = color
                            },
                            onDynamicColorChanged = { useDynamicColors ->
                                useDynamicColor = useDynamicColors
                            },
                            onExpressiveColorChanged = { useExpressiveColors ->
                                useExpressiveColor = useExpressiveColors
                            },
                            snackbarHostState = snackbarHostState,
                        )
                    }
                    composable(
                        "OpenClockSettingScreen",

                        ) {
                        ClockSettings(
                            navController,
                        )
                    }
                    composable(
                        "OpenAlarmSettingScreen",

                        ) {
                        AlarmSettings(
                            navController,
                        )
                    }

                    composable(
                        "OpenScreenSaverSettingScreen",

                        ) {
                        ScreenSaverSettings(
                            navController,
                        )
                    }
                    composable(
                        "OpenPomodoroSettingScreen",

                        ) {
                        PomodoroSettings(
                            navController,
                        )
                    }
                    composable(
                        "OpenTimezoneSearch",
                    ) {
                        TimezoneSearchPage(
                            navController = navController,
                            viewModel = timezoneviewModel
                        )
                    }
                    composable("fullscreen/{timerId}") { backStackEntry ->
                        val timerId =
                            backStackEntry.arguments?.getString("timerId") ?: return@composable

                        val parentEntry = remember(backStackEntry) {
                            navController.getBackStackEntry("main")
                        }
                        val sharedViewModel: TimersViewModel = viewModel(parentEntry)

                        FullscreenTimerScreen(
                            timerId = timerId,
                            viewModel = sharedViewModel,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable(
                        "OpenAboutScreen",

                        ) {
                        AboutScreen(
                            snackbarHostState = snackbarHostState,
                            navController = navController
                        )
                    }
                    composable(
                        "OpenAboutLibScreen",
                    ) {
                        AboutLibrariesScreen(navController = navController)
                    }
                    composable(
                        "OpenTermsConditionScreen",
                    ) {
                        TermsPage(navController = navController)
                    }
                    composable(
                        "OpenPrivacyPolicyScreen",
                    ) {
                        PolicyPage(navController = navController)
                    }

                    composable(
                        "OpenPomodoroScreen",

                        ) {
                        PomodoroScreen(
                            navController = navController
                        )
                    }
                    composable(TrackerRoutes.APP_USAGE) {
                        AppUsageScreen(navController, trackerViewModel)
                    }
                    composable(TrackerRoutes.BROWSER_USAGE) {
                        BrowserUsageScreen(navController, trackerViewModel)
                    }
                    composable(TrackerRoutes.ACTIVITY_HISTORY) {
                        ActivityHistoryScreen(navController, trackerViewModel)
                    }
                    composable(TrackerRoutes.REPORTS) {
                        ReportsScreen(navController, trackerViewModel)
                    }
                    composable(TrackerRoutes.SHORT_FORM) {
                        ShortFormScreen(navController, trackerViewModel)
                    }
                    composable(TrackerRoutes.SENSORS) {
                        SensorsScreen(navController, trackerViewModel)
                    }
                    composable(TrackerRoutes.CONNECTIVITY) {
                        ConnectivityScreen(navController, trackerViewModel)
                    }
                    composable(TrackerRoutes.SETTINGS) {
                        TrackerSettingsScreen(navController, trackerViewModel)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        HourIconManager.syncIconAndSchedule(applicationContext)
    }

    class HourIconReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            HourIconManager.syncIconAndSchedule(context.applicationContext)
        }
    }

    object HourIconManager {
        private const val ACTION_UPDATE_HOUR_ICON =
            "com.pranshulgg.clockmaster.ACTION_UPDATE_HOUR_ICON"
        private const val REQUEST_CODE = 7012

        fun currentHour12(calendar: Calendar = Calendar.getInstance()): Int {
            val h = calendar.get(Calendar.HOUR)
            return if (h == 0) 12 else h
        }

        fun syncIconAndSchedule(context: Context) {
            updateLauncherIcon(context)
            scheduleNextHourInexact(context)
        }

        fun updateLauncherIcon(context: Context) {
            val targetHour = currentHour12()
            val pm = context.packageManager
            val targetClass = "com.pranshulgg.clockmaster.ClockIcon$targetHour"
            val targetComponent = ComponentName(context, targetClass)

            val alreadyEnabled = pm.getComponentEnabledSetting(targetComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED

            // Enable target alias first so launcher never sees zero active aliases.
            if (!alreadyEnabled) {
                pm.setComponentEnabledSetting(
                    targetComponent,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }

            for (h in 1..12) {
                if (h == targetHour) continue
                val other = ComponentName(context, "com.pranshulgg.clockmaster.ClockIcon$h")
                if (pm.getComponentEnabledSetting(other) !=
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                ) {
                    pm.setComponentEnabledSetting(
                        other,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            }
        }

        private fun scheduleNextHourInexact(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val nextHour = Calendar.getInstance().apply {
                add(Calendar.HOUR_OF_DAY, 1)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

            val intent = Intent(context, HourIconReceiver::class.java).apply {
                action = ACTION_UPDATE_HOUR_ICON
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.set(AlarmManager.RTC, nextHour, pendingIntent)
        }
    }

}

