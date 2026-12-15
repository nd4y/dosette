package icu.nd4y.dosette.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import icu.nd4y.dosette.ui.appointments.AppointmentEditScreen
import icu.nd4y.dosette.ui.appointments.AppointmentsScreen
import icu.nd4y.dosette.ui.backup.BackupScreen
import icu.nd4y.dosette.ui.cabinet.CabinetScreen
import icu.nd4y.dosette.ui.designsystem.rememberDirectionalMotion
import icu.nd4y.dosette.ui.meddetail.MedDetailScreen
import icu.nd4y.dosette.ui.mededit.MedEditScreen
import icu.nd4y.dosette.ui.more.MoreScreen
import icu.nd4y.dosette.ui.navigation.AppointmentEditKey
import icu.nd4y.dosette.ui.navigation.AppointmentsKey
import icu.nd4y.dosette.ui.navigation.BackupKey
import icu.nd4y.dosette.ui.navigation.CabinetKey
import icu.nd4y.dosette.ui.navigation.MedDetailKey
import icu.nd4y.dosette.ui.navigation.MedEditKey
import icu.nd4y.dosette.ui.navigation.MoreKey
import icu.nd4y.dosette.ui.navigation.ProfilesKey
import icu.nd4y.dosette.ui.navigation.SettingsKey
import icu.nd4y.dosette.ui.navigation.StatsKey
import icu.nd4y.dosette.ui.navigation.WatchInstallKey
import icu.nd4y.dosette.ui.profiles.ProfilesScreen
import icu.nd4y.dosette.ui.settings.SettingsScreen
import icu.nd4y.dosette.ui.stats.StatsScreen
import icu.nd4y.dosette.ui.theme.DosetteTheme
import icu.nd4y.dosette.ui.today.TodayScreen
import icu.nd4y.dosette.ui.watchinstall.WatchInstallScreen

@Composable
fun DosetteRoot(modifier: Modifier = Modifier) {
    var selectedTab by rememberSaveable { mutableStateOf(DosetteTab.Today) }
    // Bumped when the Today tab is tapped while already selected — the
    // timeline scrolls back to today (a tab reused as a "go home" button).
    var todayReselects by remember { mutableIntStateOf(0) }

    val cabinetBackStack = rememberNavBackStack(CabinetKey)
    val moreBackStack = rememberNavBackStack(MoreKey)
    val bottomBarVisible =
        when (selectedTab) {
            DosetteTab.Cabinet -> cabinetBackStack.size <= 1
            DosetteTab.More -> moreBackStack.size <= 1
            else -> true
        }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        bottomBar = {
            AnimatedVisibility(
                visible = bottomBarVisible,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                DosetteNavigationBar(selectedTab) { tab ->
                    if (tab == DosetteTab.Today && selectedTab == tab) {
                        todayReselects++
                    } else {
                        selectedTab = tab
                    }
                }
            }
        },
    ) { padding ->
        val tabMotion = rememberDirectionalMotion()
        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = { tabMotion.transform(forward = targetState > initialState) },
            label = "tab",
        ) { tab ->
            TabContent(
                tab = tab,
                padding = padding,
                cabinetBackStack = cabinetBackStack,
                moreBackStack = moreBackStack,
                todayReselects = todayReselects,
            )
        }
    }
}

@Composable
private fun TabContent(
    tab: DosetteTab,
    padding: PaddingValues,
    cabinetBackStack: NavBackStack<NavKey>,
    moreBackStack: NavBackStack<NavKey>,
    todayReselects: Int,
) {
    val navMotion = rememberDirectionalMotion()
    when (tab) {
        DosetteTab.Cabinet -> {
            NavDisplay(
                backStack = cabinetBackStack,
                onBack = { cabinetBackStack.removeLastOrNull() },
                transitionSpec = { navMotion.transform(forward = true) },
                popTransitionSpec = { navMotion.transform(forward = false) },
                predictivePopTransitionSpec = { navMotion.transform(forward = false) },
                entryDecorators =
                    listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                entryProvider =
                    entryProvider {
                        entry<CabinetKey> {
                            CabinetScreen(
                                contentPadding = padding,
                                onAddMedication = { cabinetBackStack.push(MedEditKey()) },
                                onOpenMedication = { id -> cabinetBackStack.push(MedDetailKey(id)) },
                            )
                        }
                        entry<MedEditKey> { key ->
                            MedEditScreen(
                                medicationId = key.medicationId,
                                contentPadding = padding,
                                onDone = { cabinetBackStack.removeLastOrNull() },
                                onBackOut = { cabinetBackStack.removeLastOrNull() },
                            )
                        }
                        entry<MedDetailKey> { key ->
                            MedDetailScreen(
                                medicationId = key.medicationId,
                                contentPadding = padding,
                                onBack = { cabinetBackStack.removeLastOrNull() },
                                onEdit = { cabinetBackStack.push(MedEditKey(key.medicationId)) },
                            )
                        }
                    },
            )
        }

        DosetteTab.Today -> {
            TodayScreen(contentPadding = padding, reselectTick = todayReselects)
        }

        DosetteTab.More -> {
            NavDisplay(
                backStack = moreBackStack,
                onBack = { moreBackStack.removeLastOrNull() },
                transitionSpec = { navMotion.transform(forward = true) },
                popTransitionSpec = { navMotion.transform(forward = false) },
                predictivePopTransitionSpec = { navMotion.transform(forward = false) },
                entryDecorators =
                    listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                entryProvider =
                    entryProvider {
                        entry<MoreKey> {
                            MoreScreen(
                                contentPadding = padding,
                                onOpenProfiles = { moreBackStack.push(ProfilesKey) },
                                onOpenSettings = { moreBackStack.push(SettingsKey) },
                                onOpenAppointments = { moreBackStack.push(AppointmentsKey) },
                                onOpenStats = { moreBackStack.push(StatsKey) },
                                onOpenBackup = { moreBackStack.push(BackupKey) },
                            )
                        }
                        entry<BackupKey> {
                            BackupScreen(
                                contentPadding = padding,
                                onBack = { moreBackStack.removeLastOrNull() },
                            )
                        }
                        entry<AppointmentsKey> {
                            AppointmentsScreen(
                                contentPadding = padding,
                                onBack = { moreBackStack.removeLastOrNull() },
                                onAdd = { moreBackStack.push(AppointmentEditKey()) },
                                onOpen = { id -> moreBackStack.push(AppointmentEditKey(id)) },
                            )
                        }
                        entry<AppointmentEditKey> { key ->
                            AppointmentEditScreen(
                                appointmentId = key.appointmentId,
                                contentPadding = padding,
                                onDone = { moreBackStack.removeLastOrNull() },
                            )
                        }
                        entry<StatsKey> {
                            StatsScreen(
                                contentPadding = padding,
                                onBack = { moreBackStack.removeLastOrNull() },
                            )
                        }
                        entry<SettingsKey> {
                            SettingsScreen(
                                contentPadding = padding,
                                onBack = { moreBackStack.removeLastOrNull() },
                                onOpenWatch = { moreBackStack.push(WatchInstallKey) },
                            )
                        }
                        entry<WatchInstallKey> {
                            WatchInstallScreen(
                                contentPadding = padding,
                                onBack = { moreBackStack.removeLastOrNull() },
                            )
                        }
                        entry<ProfilesKey> {
                            ProfilesScreen(
                                contentPadding = padding,
                                onBack = { moreBackStack.removeLastOrNull() },
                            )
                        }
                    },
            )
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true)
@Composable
private fun DosetteRootPreview() {
    DosetteTheme(dynamicColor = false) {
        DosetteRoot()
    }
}

/** A double tap during the transition must not stack the same screen twice. */
private fun NavBackStack<NavKey>.push(key: NavKey) {
    if (lastOrNull() != key) add(key)
}
