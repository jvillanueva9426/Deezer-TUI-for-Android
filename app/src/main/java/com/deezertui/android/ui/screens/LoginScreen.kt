package com.deezertui.android.ui.screens

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.deezertui.android.core.DeezerCrypto
import com.deezertui.android.core.FamilyProfile
import com.deezertui.android.ui.AuthState
import com.deezertui.android.ui.components.DeezerBrandHeader
import com.deezertui.android.ui.components.TuiBorderBox
import com.deezertui.android.ui.components.TuiButton
import com.deezertui.android.ui.i18n.AppStrings
import com.deezertui.android.ui.theme.LocalDeezerPalette

private const val DEEZER_ELECTRON_LOGIN_URL = "https://www.deezer.com/desktop/login/electron/callback"

internal fun readClipboardText(context: Context): String? {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}

@Composable
fun LoginScreen(
    state: AuthState.LoggedOut,
    strings: AppStrings,
    onLoginWithToken: (String) -> Unit,
    onOpenWebLogin: () -> Unit,
    onImportDesktopConfig: (String) -> Unit,
) {
    val palette = LocalDeezerPalette.current
    val context = LocalContext.current

    var showArlBox by remember { mutableStateOf(true) }
    var tokenInput by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var showConfigImport by remember { mutableStateOf(false) }
    var configJsonText by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DeezerBrandHeader(subtitle = strings.loginSubtitle)

            Spacer(Modifier.height(26.dp))

            // Primary Web Login button (in-app WebView)
            TuiButton(
                label = if (state.isLoading) strings.connecting else strings.loginWithBrowser,
                icon = Icons.Default.Language,
                onClick = onOpenWebLogin,
                primary = true,
                enabled = !state.isLoading,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(10.dp))

            TuiButton(
                label = strings.loginWithExternalBrowser,
                icon = Icons.Default.OpenInBrowser,
                onClick = {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(DEEZER_ELECTRON_LOGIN_URL))
                    runCatching { context.startActivity(intent) }
                },
                enabled = !state.isLoading,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(18.dp))

            // Direct ARL Token Box (keeps token 100% intact)
            if (showArlBox) {
                TuiBorderBox(
                    title = strings.loginWithArlTitle,
                    trailingTitle = "${tokenInput.trim().length} hex",
                    focused = tokenInput.isNotEmpty(),
                    backgroundColor = palette.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                                .background(palette.background)
                                .border(1.dp, palette.border, RoundedCornerShape(4.dp))
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicTextField(
                                value = tokenInput,
                                onValueChange = { tokenInput = it },
                                singleLine = true,
                                visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation('•'),
                                textStyle = TextStyle(
                                    color = palette.text,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp,
                                ),
                                cursorBrush = SolidColor(palette.primary),
                                modifier = Modifier.weight(1f),
                                decorationBox = { inner ->
                                    if (tokenInput.isEmpty()) {
                                        Text(
                                            text = strings.arlPlaceholder,
                                            color = palette.textDim,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                        )
                                    }
                                    inner()
                                },
                            )
                            IconButton(
                                onClick = { showToken = !showToken },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = if (showToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle visibility",
                                    tint = palette.textDim,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = { readClipboardText(context)?.let { tokenInput = it } },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentPaste,
                                    contentDescription = strings.pasteFromClipboard,
                                    tint = palette.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        Text(
                            text = strings.arlHelper,
                            color = palette.textDim,
                            fontSize = 11.sp,
                        )

                        TuiButton(
                            label = if (state.isLoading) strings.connecting else strings.connectWithToken,
                            icon = Icons.Default.Key,
                            onClick = { onLoginWithToken(tokenInput) },
                            secondary = true,
                            enabled = !state.isLoading && tokenInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            TuiButton(
                label = strings.importConfigJson,
                icon = Icons.Default.UploadFile,
                onClick = { showConfigImport = !showConfigImport },
                modifier = Modifier.fillMaxWidth(),
            )

            if (showConfigImport) {
                Spacer(Modifier.height(10.dp))
                TuiBorderBox(
                    title = "config.json",
                    focused = true,
                    backgroundColor = palette.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.background)
                                .border(1.dp, palette.border)
                                .padding(8.dp),
                        ) {
                            BasicTextField(
                                value = configJsonText,
                                onValueChange = { configJsonText = it },
                                textStyle = TextStyle(
                                    color = palette.text,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                ),
                                cursorBrush = SolidColor(palette.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(96.dp),
                                decorationBox = { inner ->
                                    if (configJsonText.isEmpty()) {
                                        Text(
                                            text = "{ \"arl\": \"...\", \"quality\": \"FLAC\" }",
                                            color = palette.textDim,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                        )
                                    }
                                    inner()
                                },
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TuiButton(
                                label = strings.pasteFromClipboard,
                                icon = Icons.Default.ContentPaste,
                                onClick = { readClipboardText(context)?.let { configJsonText = it } },
                                modifier = Modifier.weight(1f),
                            )
                            TuiButton(
                                label = strings.save,
                                icon = Icons.Default.Check,
                                onClick = {
                                    showConfigImport = false
                                    onImportDesktopConfig(configJsonText)
                                },
                                primary = true,
                                enabled = configJsonText.isNotBlank(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            if (state.error != null) {
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .border(1.dp, palette.error, RoundedCornerShape(4.dp))
                        .background(palette.error.copy(alpha = 0.14f))
                        .padding(12.dp),
                ) {
                    Text(
                        text = state.error,
                        color = palette.error,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

internal fun clearWebViewSession() {
    runCatching {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies(null)
        cm.flush()
    }
    runCatching {
        WebStorage.getInstance().deleteAllData()
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginScreen(
    onArlCaptured: (String) -> Unit,
    onClose: () -> Unit,
) {
    val palette = LocalDeezerPalette.current
    var captured by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
            }
            webViewRef = null
        }
    }

    fun tryCaptureFromCookies(): Boolean {
        val cm = CookieManager.getInstance()
        val cookies = listOf(
            cm.getCookie("https://www.deezer.com"),
            cm.getCookie("https://deezer.com"),
        ).filterNotNull().joinToString("; ")
        val arl = DeezerCrypto.parseArlInput(cookies)
        if (arl != null && !captured) {
            captured = true
            clearWebViewSession()
            onArlCaptured(arl)
            return true
        }
        return false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .background(palette.surface)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = palette.text)
            }
            Text(
                text = "deezer.com Login",
                color = palette.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        HorizontalDivider(thickness = 1.dp, color = palette.border)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                CookieManager.getInstance().setAcceptCookie(true)
                WebView(ctx).apply {
                    webViewRef = this
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.userAgentString =
                        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val uri = request?.url ?: return true
                            val url = uri.toString()
                            if (url.startsWith("deezer://autolog/", ignoreCase = true)) {
                                val arl = DeezerCrypto.parseArlInput(url)
                                if (arl != null && !captured) {
                                    captured = true
                                    clearWebViewSession()
                                    onArlCaptured(arl)
                                }
                                return true
                            }
                            // Only allow HTTPS navigation inside the login WebView (blocks file://, content://, intent://, http://)
                            return !uri.scheme.equals("https", ignoreCase = true)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            tryCaptureFromCookies()
                        }
                    }
                    loadUrl(DEEZER_ELECTRON_LOGIN_URL)
                }
            },
        )
    }
}

@Composable
fun FamilyProfilePickerScreen(
    profiles: List<FamilyProfile>,
    strings: AppStrings,
    onSelect: (FamilyProfile) -> Unit,
    onCancel: () -> Unit,
) {
    val palette = LocalDeezerPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DeezerBrandHeader()
            Spacer(Modifier.height(24.dp))
            TuiBorderBox(
                title = strings.selectFamilyProfile,
                focused = true,
                backgroundColor = palette.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    profiles.forEach { profile ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(profile) }
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Person, contentDescription = null, tint = palette.primary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile.name.ifEmpty { "Profile #${profile.userId}" },
                                    color = palette.text,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "ID: ${profile.userId}",
                                    color = palette.textDim,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                )
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = palette.textDim)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            TuiButton(label = strings.cancel, onClick = onCancel, modifier = Modifier.fillMaxWidth())
        }
    }
}
