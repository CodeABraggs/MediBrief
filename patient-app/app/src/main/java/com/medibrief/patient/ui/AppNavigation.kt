package com.medibrief.patient.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.medibrief.patient.data.Repository
import com.medibrief.patient.data.Visit
import com.medibrief.patient.ui.auth.AuthScreen
import com.medibrief.patient.ui.home.HomeScreen
import com.medibrief.patient.ui.home.HealthProfileScreen
import com.medibrief.patient.ui.reports.ReportViewerScreen
import com.medibrief.patient.ui.reports.ReportsScreen
import com.medibrief.patient.ui.visit.DoneScreen
import com.medibrief.patient.ui.visit.FollowUpScreen
import com.medibrief.patient.ui.visit.NewVisitScreen
import com.medibrief.patient.ui.visit.ReviewScreen
import com.medibrief.patient.ui.visit.VisitsScreen
import com.medibrief.patient.ui.visit.VisitSummaryScreen

/**
 * Shows the login screen when nobody is logged in; otherwise the app's screens:
 * home, reports, report viewer, new visit (doctor, describe, documents), follow-up questions,
 * review (check, edit and submit), done, my visits.
 */
@Composable
fun AppNavigation(repository: Repository) {
    val session by repository.session.session.collectAsStateWithLifecycle()
    val current = session
    if (current == null) {
        AuthScreen(repository)
        return
    }

    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                name = current.fullName,
                repository = repository,
                onNewVisit = { nav.navigate("newVisit") },
                onContinueDraft = { visit -> nav.navigate(routeFor(visit)) },
                onReports = { nav.navigate("reports") },
                onVisits = { nav.navigate("visits") },
                onHealthProfile = { nav.navigate("healthProfile") },
                onLogout = repository::logout,
            )
        }
        composable("healthProfile") {
            HealthProfileScreen(repository, onBack = nav::popBackStack)
        }
        composable("reports") {
            ReportsScreen(repository, onBack = nav::popBackStack, onViewImage = { nav.navigate("viewer/$it") })
        }
        composable("viewer/{id}", listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            ReportViewerScreen(entry.arguments!!.getLong("id"), onBack = nav::popBackStack)
        }
        composable("newVisit") {
            NewVisitScreen(repository, onBack = nav::popBackStack, onSent = { visit -> afterVisitStep(nav, visit) })
        }
        composable("followUp/{id}", listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            FollowUpScreen(repository, entry.arguments!!.getLong("id"), onBack = { nav.popBackStack("home", false) },
                onDone = { visit -> afterVisitStep(nav, visit) })
        }
        composable("review/{id}", listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            ReviewScreen(repository, entry.arguments!!.getLong("id"), onBack = { nav.popBackStack("home", false) },
                onSubmitted = { visit -> afterVisitStep(nav, visit) })
        }
        composable("done/{doctor}") { entry ->
            DoneScreen(Uri.decode(entry.arguments?.getString("doctor") ?: "the doctor"),
                onHome = { nav.popBackStack("home", false) })
        }
        composable("visits") {
            VisitsScreen(repository, onBack = nav::popBackStack, onContinue = { visit -> nav.navigate(routeFor(visit)) },
                onSummary = { nav.navigate("visitSummary/$it") })
        }
        composable("visitSummary/{id}", listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            VisitSummaryScreen(repository, entry.arguments!!.getLong("id"), onBack = nav::popBackStack)
        }
    }
}

/** After each step: the next question, the review page, or the "done" screen. */
private fun afterVisitStep(nav: NavHostController, visit: Visit) {
    nav.navigate(routeFor(visit)) { popUpTo("home") }
}

/** Where a visit continues, from its status. A visit that failed after submitting goes back to review. */
private fun routeFor(visit: Visit): String = when {
    visit.status == "READY" -> "done/${Uri.encode(visit.doctorName ?: "the doctor")}"
    visit.isWaitingForReview || visit.status == "FORMATTING" -> "review/${visit.id}"
    visit.status == "FAILED" && visit.submitted -> "review/${visit.id}"
    else -> "followUp/${visit.id}"
}
