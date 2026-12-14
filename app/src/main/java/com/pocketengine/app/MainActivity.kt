package com.pocketengine.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketengine.app.ui.PocketApp
import com.pocketengine.app.ui.theme.PocketTheme

class MainActivity : ComponentActivity() {

    private var locked by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = AppContainer.init(this)
        locked = container.engine.pin.hasPin()
        enableEdgeToEdge()
        setContent {
            PocketTheme {
                Surface(Modifier.fillMaxSize()) {
                    if (locked) {
                        PinLockScreen(onUnlocked = { locked = false })
                    } else {
                        PocketApp()
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val engine = AppContainer.require().engine
        if (engine.autoLock.shouldLock()) {
            locked = true
        }
        engine.autoLock.clearBackground()
    }

    override fun onStop() {
        super.onStop()
        AppContainer.require().engine.autoLock.recordBackground()
    }
}

@Composable
private fun PinLockScreen(onUnlocked: () -> Unit) {
    val engine = AppContainer.require().engine
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var verifying by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("PocketEngine", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Nhập mã PIN 6 số để mở khóa", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = pin,
            onValueChange = { if (it.length <= 6) pin = it },
            label = { Text("Mã PIN") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            singleLine = true,
            enabled = !verifying,
            modifier = Modifier.fillMaxWidth()
        )
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                if (verifying) return@Button
                verifying = true
                error = null
                scope.launch {
                    try {
                        val ok = withContext(Dispatchers.IO) { engine.pin.verifyPin(pin) }
                        if (ok) {
                            onUnlocked()
                        } else {
                            error = "Mã PIN không đúng."
                            pin = ""
                        }
                    } catch (e: Exception) {
                        error = e.message ?: "Không thể mở khóa."
                    } finally {
                        verifying = false
                    }
                }
            },
            enabled = !verifying,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (verifying) "Đang kiểm tra..." else "Mở khóa")
        }
    }
}
