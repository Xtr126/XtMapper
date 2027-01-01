package xtr.keymapper.ui.home.destinations

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import xtr.keymapper.R
import xtr.keymapper.ui.home.KeymapperTheme
import xtr.keymapper.ui.navigation.ServiceStatusPill

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun HelpScreen(
    docsUrl: String = stringResource(R.string.help_docs_url),
    isServiceActive: Boolean = false,
    onOpenExternal: (String) -> Unit = {},
    onOpenDrawer: (() -> Unit)? = null,
    onServiceStatusClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val isInspectionMode = LocalInspectionMode.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = KeymapperTheme.Background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.nav_help),
                        color = KeymapperTheme.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    if (onOpenDrawer != null) {
                        xtr.keymapper.ui.navigation.XtTooltip(text = stringResource(R.string.nav_open_menu)) {
                            IconButton(onClick = onOpenDrawer) {
                                Icon(
                                    imageVector = Icons.Default.Menu,
                                    contentDescription = stringResource(R.string.nav_open_menu),
                                    tint = KeymapperTheme.TextPrimary,
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { webViewRef?.reload() },
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.help_reload),
                            tint = KeymapperTheme.TextPrimary,
                        )
                    }
                    IconButton(
                        onClick = { onOpenExternal(docsUrl) },
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInBrowser,
                            contentDescription = stringResource(R.string.help_open_external),
                            tint = KeymapperTheme.TextPrimary,
                        )
                    }
                    if (onOpenDrawer != null) {
                        ServiceStatusPill(
                            isServiceActive = isServiceActive,
                            onClick = onServiceStatusClick,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = KeymapperTheme.Background,
                    scrolledContainerColor = KeymapperTheme.Surface,
                    titleContentColor = KeymapperTheme.TextPrimary,
                ),
            )
        },
    ) { innerPadding ->
        if (isInspectionMode) {
            HelpPreviewFallback(
                docsUrl = docsUrl,
                onOpenExternal = onOpenExternal,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        } else {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                factory = { context ->
                    val assetLoader = WebViewAssetLoader.Builder()
                        .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(context))
                        .build()

                    WebView(context).apply {
                        webViewClient = object : WebViewClientCompat() {
                            override fun onReceivedHttpError(
                                view: WebView,
                                request: WebResourceRequest,
                                errorResponse: WebResourceResponse,
                            ) {
                                val path = request.url.path
                                if (path != null && !path.contains("index.html")) {
                                    view.loadUrl("${request.url}/index.html")
                                }
                                super.onReceivedHttpError(view, request, errorResponse)
                            }

                            override fun shouldInterceptRequest(
                                view: WebView,
                                request: WebResourceRequest,
                            ): WebResourceResponse? {
                                var url = request.url
                                val urlPath = url.path

                                if (urlPath != null && urlPath.endsWith("/") && !urlPath.contains("index.html")) {
                                    url = url.buildUpon().appendPath("index.html").build()
                                }

                                return assetLoader.shouldInterceptRequest(url)
                            }
                        }

                        settings.apply {
                            javaScriptEnabled = true
                            javaScriptCanOpenWindowsAutomatically = true
                            domStorageEnabled = true
                        }

                        setOnTouchListener { v, event ->
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                                    v.parent?.requestDisallowInterceptTouchEvent(true)
                                }
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                    v.parent?.requestDisallowInterceptTouchEvent(false)
                                }
                            }
                            false
                        }

                        tag = docsUrl
                        loadUrl(docsUrl)
                        webViewRef = this
                    }
                },
                update = { view ->
                    webViewRef = view
                    if (view.tag != docsUrl) {
                        view.tag = docsUrl
                        view.loadUrl(docsUrl)
                    }
                },
                onRelease = { view ->
                    if (webViewRef === view) {
                        webViewRef = null
                    }
                    view.stopLoading()
                    view.destroy()
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HelpPreviewFallback(
    docsUrl: String,
    onOpenExternal: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface),
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                            contentDescription = null,
                            tint = KeymapperTheme.Accent,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.help_preview_title),
                            color = KeymapperTheme.TextPrimary,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = stringResource(R.string.help_preview_subtitle),
                        color = KeymapperTheme.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = KeymapperTheme.SurfaceElevated,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = docsUrl,
                            color = KeymapperTheme.TextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = stringResource(R.string.help_quick_links),
                        color = KeymapperTheme.TextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    val topicLabels = listOf(
                        R.string.help_topic_activation,
                        R.string.help_topic_virtual_desktop,
                        R.string.help_topic_shortcuts,
                        R.string.help_topic_logs,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        topicLabels.forEach { labelRes ->
                            AssistChip(
                                onClick = { onOpenExternal(docsUrl) },
                                label = { Text(text = stringResource(labelRes)) },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = KeymapperTheme.SurfaceElevated,
                                    labelColor = KeymapperTheme.TextPrimary,
                                ),
                                border = AssistChipDefaults.assistChipBorder(
                                    enabled = true,
                                    borderColor = KeymapperTheme.Border,
                                ),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = { onOpenExternal(docsUrl) },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = KeymapperTheme.Accent,
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInBrowser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.help_open_external))
                    }
                }
            }
        }
    }
}
