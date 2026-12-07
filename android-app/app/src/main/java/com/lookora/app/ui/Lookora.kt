package com.lookora.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lookora.app.LookoraModel
import com.lookora.app.Remote
import com.lookora.app.data.Credentials
import com.lookora.app.data.Profile
import com.lookora.app.data.Registration
import com.lookora.app.data.Repository
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Currency

private val violet = Color(0xFF7C3AED)
private val plum = Color(0xFF211332)
private val lavender = Color(0xFFE9D5FF)
private val light = lightColorScheme(
    primary = violet, onPrimary = Color.White, primaryContainer = lavender, onPrimaryContainer = plum,
    secondary = Color(0xFF634986), secondaryContainer = Color(0xFFF0E3FB), onSecondaryContainer = plum,
    background = Color(0xFFFAF9FC), surface = Color(0xFFFAF9FC), onSurface = plum,
    surfaceVariant = Color(0xFFF0EBF5), onSurfaceVariant = Color(0xFF514461),
)
private val dark = darkColorScheme(
    primary = Color(0xFFD6BBFF), onPrimary = Color(0xFF35175B), primaryContainer = Color(0xFF4F2778),
    onPrimaryContainer = Color(0xFFF3E5FF), secondaryContainer = Color(0xFF463650),
    background = Color(0xFF1A1026), surface = Color(0xFF1A1026), onSurface = Color(0xFFF4ECFA),
    surfaceVariant = Color(0xFF34263F), onSurfaceVariant = Color(0xFFE0D2E7),
)

@Composable
fun Lookora(model: LookoraModel) {
    val startup by model.startup.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(notice) {
        notice?.let { snackbar.showSnackbar(it); model.clearMessage() }
    }
    val appearance = startup?.first?.theme
    val night = appearance == "Dark" || (appearance != "Light" && isSystemInDarkTheme())
    MaterialTheme(colorScheme = if (night) dark else light) {
        val session = startup?.second
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { insets ->
            Box(Modifier.fillMaxSize().padding(insets)) {
                when {
                    startup == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    session != null -> key(session.profile.id) { Marketplace(model, session.profile) }
                    startup?.first?.seenIntro == false -> Intro(model::intro)
                    else -> SignIn(model)
                }
                AnimatedVisibility(busy, Modifier.align(Alignment.TopCenter)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun Intro(next: () -> Unit) {
    Page {
        Hero("Lookora", "Your Style.\nYour Identity.", "Find and book beauty, grooming, and wellness appointments.")
        Button(next, Modifier.fillMaxWidth()) { Text("Get started") }
    }
}

@Composable
private fun SignIn(model: LookoraModel) {
    var create by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var role by rememberSaveable { mutableStateOf("CUSTOMER") }
    val busy by model.busy.collectAsStateWithLifecycle()
    Page {
        Hero("Lookora", if (create) "Make it yours." else "Welcome back.", "Your Style. Your Identity.")
        if (create) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(role == "CUSTOMER", { role = "CUSTOMER" }, { Text("Customer") })
                FilterChip(role == "SALON_OWNER", { role = "SALON_OWNER" }, { Text("Salon owner") })
            }
            Field(name, { name = it }, "Display name")
        }
        Field(email, { email = it }, "Email", keyboard = KeyboardType.Email)
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password") },
            supportingText = if (create) ({ Text("Use at least 12 characters") }) else null,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true)
        Button(
            onClick = {
                if (create) model.action { register(Registration(email.trim(), password, name.trim(), role)) }
                else model.action { login(Credentials(email.trim(), password)) }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy && email.isNotBlank() && password.isNotBlank() && (!create || name.isNotBlank() && password.length >= 12),
        ) { Text(if (create) "Create account" else "Sign in") }
        TextButton({ create = !create; password = "" }) { Text(if (create) "I already have an account" else "Create an account") }
    }
}

private data class Tab(val title: String, val icon: ImageVector)
private val customerTabs = listOf(
    Tab("Explore", Icons.Outlined.Home), Tab("Visits", Icons.Outlined.DateRange),
    Tab("Saved", Icons.Outlined.FavoriteBorder), Tab("Assistant", Icons.Outlined.Star), Tab("Account", Icons.Outlined.Person),
)
private val ownerTabs = listOf(
    Tab("Studios", Icons.Outlined.Home), Tab("Bookings", Icons.Outlined.DateRange),
    Tab("Insights", Icons.Outlined.Star), Tab("Account", Icons.Outlined.Person),
)

@Composable
private fun Marketplace(model: LookoraModel, profile: Profile) {
    val owner = profile.role == "SALON_OWNER"
    val tabs = if (owner) ownerTabs else customerTabs
    var tab by rememberSaveable { mutableStateOf(0) }
    var salon by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(salon != null) { salon = null }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val current = salon
            if (current != null) {
                if (owner) Studio(model, current) { salon = null }
                else SalonDetail(model, current) { salon = null }
            } else if (owner) {
                when (tab) {
                    0 -> Studios(model) { salon = it }
                    1 -> OwnerAppointments(model)
                    2 -> OwnerInsights(model)
                    else -> Account(model, profile)
                }
            } else {
                when (tab) {
                    0 -> Explore(model, profile) { salon = it }
                    1 -> Visits(model)
                    2 -> Saved(model) { salon = it }
                    3 -> Assistant(model) { salon = it }
                    else -> Account(model, profile)
                }
            }
        }
        if (salon == null) {
            NavigationBar(windowInsets = WindowInsets(0, 0, 0, 0)) {
                tabs.forEachIndexed { index, item ->
                    NavigationBarItem(selected = index == tab, onClick = { tab = index },
                        icon = { Icon(item.icon, contentDescription = null) }, label = { Text(item.title) })
                }
            }
        }
    }
}

@Composable
private fun Account(model: LookoraModel, profile: Profile) {
    var name by rememberSaveable(profile.displayName) { mutableStateOf(profile.displayName) }
    val startup by model.startup.collectAsStateWithLifecycle()
    Page {
        Heading("Your account", profile.email)
        Field(name, { name = it }, "Display name")
        Button(onClick = { model.action("Profile saved") { this.profile(name.trim()) } },
            enabled = name.isNotBlank() && name.trim() != profile.displayName) { Text("Save profile") }
        Heading("Appearance")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("System", "Light", "Dark").forEach { theme ->
                FilterChip(startup?.first?.theme == theme, { model.theme(theme) }, { Text(theme) })
            }
        }
        OutlinedButton({ model.action { logout() } }) { Text("Sign out") }
    }
}

@Composable
internal fun Page(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
    )
}

@Composable
internal fun Hero(label: String, title: String, subtitle: String) {
    Column(
        Modifier.fillMaxWidth().background(
            Brush.linearGradient(listOf(plum, Color(0xFF502675))), RoundedCornerShape(30.dp),
        ).padding(horizontal = 24.dp, vertical = 30.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, color = lavender, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Text(title, color = Color.White, style = MaterialTheme.typography.displaySmall, fontFamily = FontFamily.Serif)
        Text(subtitle, color = Color(0xFFF5EBFF), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun Heading(title: String, sub: String? = null, back: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (back != null) IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Go back") }
        Column {
            Text(title, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Serif)
            sub?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
internal fun Empty(title: String, description: String) = Panel {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    Text(description, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun Field(
    value: String, change: (String) -> Unit, label: String,
    keyboard: KeyboardType = KeyboardType.Text, multiline: Boolean = false,
) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = !multiline, maxLines = if (multiline) 4 else 1,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard), shape = RoundedCornerShape(14.dp))
}

@Composable
internal fun <T> Load(
    model: LookoraModel, requestKey: Any?, query: suspend Repository.() -> T, content: @Composable (T) -> Unit,
) {
    var state by remember(requestKey) { mutableStateOf<Remote<T>>(Remote.Loading) }
    var retry by remember { mutableStateOf(0) }
    val generation by model.generation.collectAsStateWithLifecycle()
    LaunchedEffect(requestKey, retry, generation) { state = model.read(query) }
    when (val result = state) {
        Remote.Loading -> Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(28.dp))
        }
        is Remote.Failed -> Panel {
            Text(result.message)
            TextButton({ state = Remote.Loading; retry += 1 }) { Text("Retry") }
        }
        is Remote.Ready -> content(result.data)
    }
}

@Composable
internal fun Editor(
    title: String, dismiss: () -> Unit, save: () -> Unit, canSave: Boolean = true,
    action: String = "Save", content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss, title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) },
        confirmButton = { TextButton(save, enabled = canSave) { Text(action) } },
        dismissButton = { TextButton(dismiss) { Text("Back") } },
    )
}

internal fun money(minor: Long, code: String): String {
    val currency = Currency.getInstance(code)
    val digits = currency.defaultFractionDigits.coerceAtLeast(0)
    return NumberFormat.getCurrencyInstance().apply { this.currency = currency; minimumFractionDigits = digits; maximumFractionDigits = digits }
        .format(BigDecimal.valueOf(minor, digits))
}

internal fun label(status: String): String = status.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
