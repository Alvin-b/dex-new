package com.example

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.DexRepository
import com.example.domain.UserRole
import com.example.domain.UserSession
import com.example.ui.DashboardScreen
import com.example.ui.LoginScreen
import com.example.ui.theme.DexLogisticsTheme
import com.example.ui.theme.DexNavyBackground
import com.example.ui.theme.DexOrange
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : ComponentActivity() {

    private lateinit var repository: DexRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        repository = DexRepository(applicationContext)

        setContent {
            DexLogisticsTheme {
                val context = LocalContext.current
                val scope = rememberCoroutineScope()
                val session by repository.sessionManager.sessionFlow.collectAsStateWithLifecycle(initialValue = null)

                var isLoggingIn by remember { mutableStateOf(false) }
                var loginErrorMessage by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(session) {
                    session?.let {
                        repository.setToken(it.accessToken, it.refreshToken)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(DexNavyBackground)
                ) {
                    val currentSession = session
                    if (currentSession == null) {
                        LoginScreen(
                            onLogin = { email, pass ->
                                scope.launch {
                                    isLoggingIn = true
                                    loginErrorMessage = null
                                    val result = repository.login(email, pass)
                                    if (result.isSuccess) {
                                        Toast.makeText(context, "Welcome to DEX Logistics!", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val err = result.exceptionOrNull()?.message.orEmpty()
                                        val friendly = com.example.util.ErrorFormatter.format(err, defaultTitle = "Sign In Failed")
                                        loginErrorMessage = friendly.message
                                    }
                                    isLoggingIn = false
                                }
                            },
                            isLoading = isLoggingIn,
                            errorMessage = loginErrorMessage,
                            onDismissError = { loginErrorMessage = null }
                        )
                    } else {
                        DashboardScreen(
                            session = currentSession,
                            repository = repository,
                            onLogout = {
                                scope.launch {
                                    repository.logout()
                                    Toast.makeText(context, "Signed out", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun Greeting(name: String, modifier: Modifier = Modifier) {
    Text(text = "Hello $name!", modifier = modifier)
}

@Preview(showBackground = true)
@Composable
fun GreetingPreview() {
    MyApplicationTheme { Greeting("Android") }
}
