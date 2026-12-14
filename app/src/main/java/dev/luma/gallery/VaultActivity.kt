package dev.luma.gallery

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.ui.text.input.*
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class VaultActivity : ComponentActivity() {
    @Inject lateinit var catalog: Catalog
    private val vault by viewModels<VaultSession> {
        viewModelFactory {
            initializer { VaultSession(application,catalog,takeInput()) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onCreate(savedInstanceState)
        setContent {
            val result = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
                vault.result(it.resultCode == Activity.RESULT_OK)
            }
            LaunchedEffect(vault.approval,vault.progress,vault.waiting) {
                val approval = vault.approval ?: return@LaunchedEffect
                if (!vault.waiting && vault.progress == null && vault.files != null) {
                    vault.launched()
                    try { result.launch(IntentSenderRequest.Builder(approval.sender).build()) }
                    catch (_: Exception) { vault.result(false) }
                }
            }
            VaultScreen(vault) { finish() }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!mediaManagementAllowed()) {
            vault.lock()
            finish()
            return
        }
        vault.resume()
    }
    override fun onPause() {
        if (!vault.waiting) vault.lock()
        super.onPause()
    }
    override fun onStop() {
        if (vault.waiting) vault.lock()
        super.onStop()
    }

    companion object {
        // Keep the selection out of intent extras and saved state, including large batches.
        private var inbox: VaultInput? = null
        internal fun open(context: Context,input: VaultInput) {
            inbox = input
            context.startActivity(Intent(context,VaultActivity::class.java))
        }
        private fun takeInput() = (inbox ?: VaultInput()).also { inbox = null }
    }
}

@Composable
internal fun VaultScreen(v: VaultSession,close: ()->Unit) {
    MaterialTheme(colorScheme = studioColors) {
        Surface(Modifier.fillMaxSize(),color = studioColors.background) {
            key(v.epoch) {
                val store = v.files
                var change by remember { mutableStateOf(false) }
                var preview by remember { mutableStateOf<PrivateItem?>(null) }
                fun back() {
                    when {
                        preview != null -> preview = null
                        change -> change = false
                        else -> close()
                    }
                }
                BackHandler { if (v.progress == null) back() }
                Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                    Column {
                        Row(Modifier.fillMaxWidth().height(62.dp),verticalAlignment = Alignment.CenterVertically) {
                            IconAction(Icons.AutoMirrored.Rounded.ArrowBack,"Back") { if (v.progress == null) back() }
                            Text("Private vault",Modifier.weight(1f),fontWeight = FontWeight.Bold,fontSize = 22.sp)
                            if (store != null && v.progress == null) {
                                if (preview == null && !change) IconAction(Icons.Rounded.Key,"Change PIN") { change = true }
                                IconAction(Icons.Rounded.Lock,"Lock now") { v.lock(); v.resume() }
                            }
                        }
                        v.message?.let { text ->
                            Row(Modifier.fillMaxWidth().background(studioColors.secondaryContainer),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(text,Modifier.weight(1f).padding(12.dp),style = MaterialTheme.typography.bodyMedium)
                                IconAction(Icons.Rounded.Close,"Dismiss") { v.message = null }
                            }
                        }
                        when {
                            !v.initialized -> if (v.progress == null) TextButton(onClick = close) { Text("Close vault") }
                            store == null || change -> VaultAccess(v,change) { change = false }
                            preview != null -> VaultPreview(store,preview!!,v) { preview = null }
                            else -> VaultGrid(store,v) { preview = it }
                        }
                    }
                    v.progress?.let { task ->
                        Column(Modifier.fillMaxSize().background(Color.Black.copy(.82f)).clickable {},
                            horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.Center) {
                            CircularProgressIndicator()
                            Text(task,Modifier.padding(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultAccess(v: VaultSession,change: Boolean,done: ()->Unit) {
    val setup = v.questions == null
    var recovering by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val ids = remember { mutableStateListOf(0,1,2) }
    val answers = remember { mutableStateListOf("","","") }
    val setting = setup || change || recovering
    val needsAnswers = setup || recovering
    val title = when {
        setup -> "Create your vault"
        change -> "Change PIN"
        recovering -> "Reset your PIN"
        else -> "Unlock your vault"
    }
    val validAnswers = VaultRules.normalized(answers).let { a -> a.distinct().size == 3 && a.all { it.length >= 4 } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp,vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.Lock, null,Modifier.background(studioColors.secondaryContainer,CircleShape).padding(15.dp)
            .size(34.dp),tint = studioColors.primary)
        Text(title,fontWeight = FontWeight.Bold,fontSize = 26.sp)
        if (setup) {
            Text("Use a unique 6–12 digit PIN. Files are encrypted on this device only.")
            Text("Uninstalling Luma or clearing its data destroys the vault. If you lose both your PIN and recovery answers, the files cannot be recovered.",
                color = Color(0xffffcd91),style = MaterialTheme.typography.bodyMedium)
        }
        if (!setup && !recovering) SecretField(if (change) "Current PIN" else "PIN",pin,true) { pin = it }
        if (setting) {
            SecretField(if (setup) "Create PIN" else "New PIN",next,true) { next = it }
            SecretField("Confirm PIN",repeat,true) { repeat = it }
            if (repeat.isNotBlank() && next != repeat) Text("PINs do not match.",color = studioColors.error)
        }
        if (needsAnswers) {
            Text("Recovery questions",fontWeight = FontWeight.SemiBold,fontSize = 18.sp)
            Text(if (setup) "Choose three questions and different secret answers of at least four characters. Use answers others cannot guess. Anyone who knows all three can reset your PIN."
                else "Answer all three questions. Capitalization and extra spaces are ignored.",style = MaterialTheme.typography.bodyMedium)
            repeat(3) { i ->
                var expanded by remember { mutableStateOf(false) }
                val id = if (setup) ids[i] else v.questions!![i]
                Box {
                    Row(Modifier.fillMaxWidth().clickable(enabled = setup) { expanded = true }.padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(VaultRules.questions[id],Modifier.weight(1f),color = studioColors.primary)
                        if (setup) Icon(Icons.Rounded.ArrowDropDown,"Choose question ${i+1}")
                    }
                    DropdownMenu(expanded,{ expanded = false }) {
                        VaultRules.questions.forEachIndexed { n,text ->
                            if (n !in ids) DropdownMenuItem({ Text(text) },{
                                ids[i] = n
                                answers[i] = ""
                                expanded = false
                            })
                        }
                    }
                }
                SecretField("Answer ${i+1}",answers[i],false) { answers[i] = it }
            }
        }
        val enabled = (!setting || VaultRules.validPin(next) && next == repeat) &&
            (setup || recovering || VaultRules.validPin(pin)) && (!needsAnswers || validAnswers)
        Button(onClick = {
            v.authorize(if (setup) next else pin,ids.toList(),if (needsAnswers) answers.toList() else null,
                if (change || recovering) next else null)
            pin = ""
            next = ""
            repeat = ""
            for (i in answers.indices) answers[i] = ""
            if (change) done()
        },enabled = enabled && v.progress == null,modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(when { setup -> "Create vault"; change -> "Save PIN"; recovering -> "Reset and unlock"; else -> "Unlock" })
        }
        if (!setup && !change) TextButton(onClick = {
            recovering = !recovering
            pin = ""
            next = ""
            repeat = ""
            answers.indices.forEach { answers[it] = "" }
            v.message = null
        }) { Text(if (recovering) "Use PIN instead" else "Forgot PIN?") }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SecretField(label: String,value: String,numeric: Boolean,onInput: (String)->Unit) {
    OutlinedTextField(value,{ input ->
        onInput(if (numeric) input.filter { it in '0'..'9' }.take(12) else input.take(128))
    },Modifier.fillMaxWidth(),label = { Text(label) },singleLine = true,
        shape = RoundedCornerShape(16.dp),visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false,
            keyboardType = if (numeric) KeyboardType.NumberPassword else KeyboardType.Password))
}
