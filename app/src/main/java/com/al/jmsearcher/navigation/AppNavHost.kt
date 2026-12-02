package com.al.jmsearcher.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.al.jmsearcher.feature.home.HomeScreen
import com.al.jmsearcher.feature.home.HomeViewModel
import com.al.jmsearcher.feature.tool.ToolScreen

object Routes {
    const val HOME = "home"
    const val TOOL_ID_ARG = "toolId"
    const val TOOL_PATTERN = "tool/{$TOOL_ID_ARG}"

    fun tool(toolId: String) = "tool/$toolId"
}

@Composable
fun AppNavHost(navController: NavHostController = rememberNavController()) {
    NavHost(
        navController = navController,
        startDestination = Routes.HOME,
    ) {
        composable(Routes.HOME) {
            val viewModel: HomeViewModel = viewModel()
            HomeScreen(
                viewModel = viewModel,
                onOpenTool = { toolId ->
                    viewModel.markOpened(toolId)
                    navController.navigate(Routes.tool(toolId))
                },
            )
        }

        composable(Routes.TOOL_PATTERN) { backStackEntry ->
            ToolScreen(
                toolId = backStackEntry.arguments?.getString(Routes.TOOL_ID_ARG),
                onBack = { navController.popBackStack() },
                onOpenTool = { toolId -> navController.navigate(Routes.tool(toolId)) },
            )
        }
    }
}