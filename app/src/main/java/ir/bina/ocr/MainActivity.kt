package ir.bina.ocr

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.bina.ocr.ui.BinaApp
import ir.bina.ocr.ui.BinaTheme
import ir.bina.ocr.ui.LocalPersian

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = viewModel()
            val persian = viewModel.persianActive
            BinaTheme(dynamicColor = viewModel.dynamicColors) {
                CompositionLocalProvider(
                    LocalPersian provides persian,
                    LocalLayoutDirection provides if (persian) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    BinaApp(viewModel)
                }
            }
        }
    }
}
