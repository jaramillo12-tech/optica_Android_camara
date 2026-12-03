package com.jhonier.opticacamera

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.jhonier.opticacamera.ui.CameraScreen
import com.jhonier.opticacamera.ui.CameraViewModel
import com.jhonier.opticacamera.ui.GalleryScreen
import com.jhonier.opticacamera.ui.theme.OpticaTheme

const val ROUTE_CAMERA = "camera"
const val ROUTE_GALLERY = "gallery"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            OpticaTheme {
                val navController = rememberNavController()
                val cameraViewModel: CameraViewModel = viewModel()

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_CAMERA
                ) {
                    composable(ROUTE_CAMERA) {
                        CameraScreen(
                            viewModel = cameraViewModel,
                            onOpenGallery = {
                                navController.navigate(ROUTE_GALLERY) {
                                    launchSingleTop = true
                                }
                            }
                        )
                    }
                    composable(ROUTE_GALLERY) {
                        GalleryScreen(
                            viewModel = cameraViewModel,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
