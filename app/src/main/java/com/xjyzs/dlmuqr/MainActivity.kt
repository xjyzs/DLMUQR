package com.xjyzs.dlmuqr

import android.content.Context
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.xjyzs.dlmuqr.ui.theme.DLMUQRTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter


class MainViewModel : ViewModel() {
    var isLoading by mutableStateOf(true)
    val courses = mutableStateListOf<JsonObject>()
    var semesterBeginAt by mutableLongStateOf(0)
    var week by mutableIntStateOf(1)
    var weekModified by mutableStateOf(false)
    var enablePageSwitchAnimation by mutableStateOf(false)
    var qrB64 by mutableStateOf("")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = viewModel()
            DLMUQRTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    MainUI(
                        modifier = Modifier.padding(innerPadding), viewModel
                    )
                }
            }
        }
    }
}


@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MainUI(modifier: Modifier = Modifier, viewModel: MainViewModel) {
    var buttonRect by remember { mutableStateOf(Rect.Zero) }
    var addButtonRect by remember { mutableStateOf(Rect.Zero) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var dialogExpanded by remember { mutableStateOf(false) }
    var rootDialogExpanded by remember { mutableStateOf(false) }
    var currentCourse by remember { mutableStateOf("") }
    var currentTeacher by remember { mutableStateOf("") }
    var currentCredit by remember { mutableStateOf("") }
    var modifyExpanded by remember { mutableStateOf(false) }
    var id by remember { mutableStateOf("") }
    var expireTime by remember { mutableLongStateOf(0) }
    val context = LocalContext.current
    val pref = context.getSharedPreferences("main", Context.MODE_PRIVATE)
    var authorization by remember { mutableStateOf("") }
    var load by remember { mutableStateOf(false) }
    val formatter = DateTimeFormatter.ofPattern("MM-dd").withZone(ZoneId.systemDefault())
    val formatterFull =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
    val progress = remember { Animatable(1f) }

    fun getDetails(authorization: String) {
        try {
            val jsonBase64 = authorization.split(".")[1]
            val jsonStr = String(Base64.decode(jsonBase64, Base64.DEFAULT))
            val jsonObject = Gson().fromJson(jsonStr, JsonObject::class.java)
            id = jsonObject.get("jti").asString
            expireTime = jsonObject.get("exp").asLong
        } catch (_: Exception) {
            id = ""
            expireTime = 0
        }
    }
    LaunchedEffect(Unit) {
        val activity = context as? ComponentActivity
        val window = activity?.window
        val layoutParams = window?.attributes
        layoutParams?.screenBrightness = 1f
        window?.attributes = layoutParams
        viewModel.viewModelScope.launch(Dispatchers.IO) {
            authorization = pref.getString("authorization", "")!!
            getDetails(authorization)
            if (System.currentTimeMillis() > expireTime * 1000) {
                try {
                    authorization = fetchToken(viewModel)
                } catch (e: Exception) {
                    if (e.message?.contains("denied") == true || e.message?.contains("run program \"su\"") == true) {
                        if (!pref.getBoolean("doNotShowRootDialog", false)) {
                            rootDialogExpanded = true
                        }
                    } else {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                context, e.message, Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
                viewModel.isLoading = false
                pref.edit {
                    putString("authorization", authorization)
                }
                getDetails(authorization)
            }
            if (authorization.length <= 10) {
                viewModel.viewModelScope.launch(Dispatchers.Main) {
                    Toast.makeText(
                        context, "请点击右上角 + 按钮添加 authorization", Toast.LENGTH_SHORT
                    ).show()
                }
            }
            load = !load
        }
    }
    LaunchedEffect(load) {
        if (authorization.length > 10) {
            viewModel.isLoading = true
            val client = OkHttpClient()
            val request =
                Request.Builder().url("https://wx.dlmu.edu.cn/weapp/api/v1/qrcode/generate")
                    .get().addHeader(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 15; 22041216C Build/AP3A.240617.008; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/116.0.0.0 Mobile Safari/537.36 XWEB/1160117 MMWEBSDK/20250201 MMWEBID/8832 MicroMessenger/8.0.60.2840(0x28003C40) WeChat/arm64 Weixin GPVersion/1 NetType/WIFI Language/zh_CN ABI/arm64 MiniProgramEnv/android"
                    ).addHeader("Accept-Encoding", "gzip,compress,br,deflate").addHeader(
                        "authorization", authorization
                    ).addHeader("charset", "utf-8").addHeader("x-client-version", "1.4.18")
                    .addHeader("content-type", "application/json").addHeader(
                        "Referer", "https://servicewechat.com/wx3bf7324a6ede01d3/98/page-frame.html"
                    ).build()

            viewModel.viewModelScope.launch(Dispatchers.IO) {
                while (true) {
                    viewModel.isLoading=true
                    try {
                        val resp = client.newCall(request).execute().body.string()
                        parseJson(resp, viewModel, context, pref)
                    } catch (_: Exception) {
                    }
                    viewModel.isLoading = false
                    withContext(AndroidUiDispatcher.Main) {
                        progress.snapTo(1f)
                        progress.animateTo(
                            targetValue = 0f, // 目标值：减少到 0
                            animationSpec = tween(
                                durationMillis = 10000, // 持续时间：10秒
                                easing = LinearEasing   // 线性动画，保证减少的速度均匀
                            )
                        )
                    }
                }
            }
        } else {
            viewModel.isLoading = false
        }
    }
    // 获取屏幕尺寸
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootSize = it.size })
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        IconButton(
            onClick = { modifyExpanded = true },
            modifier = Modifier.onGloballyPositioned { coordinates ->
                addButtonRect = coordinates.boundsInRoot()
            }) {
            Icon(Icons.Default.Add, null)
        }
    }
    if (rootDialogExpanded) {
        AlertDialog(
            onDismissRequest = { rootDialogExpanded = false },
            title = { Text("「推荐」从海大在线自动获取 authorization") },
            text = {
                Column {
                    Text("该功能需要 root 权限")
                    Text("需要在 3 天内成功登录过海大在线")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pref.edit {
                        putBoolean(
                            "doNotShowRootDialog", true
                        )
                    }; rootDialogExpanded = false
                }) { Text("不再提示") }
            })
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column {
            val imageBytes = remember(viewModel.qrB64) {
                try {
                    val pureBase64 = viewModel.qrB64.substringAfter(",")
                    Base64.decode(pureBase64, Base64.DEFAULT)
                } catch (e: Exception) {
                    null
                }
            }
            AsyncImage(
                model = imageBytes,
                contentDescription = null,
                modifier = Modifier.size(200.dp)
            )
            Spacer(Modifier.size(30.dp))
            LinearProgressIndicator(
                progress = { progress.value },
                modifier = Modifier.width(200.dp)
            )
            Text("*身份码每 10 秒自动刷新", color = MaterialTheme.colorScheme.tertiary)
        }
    }
    if (viewModel.isLoading) {
        Row(
            modifier
                .fillMaxWidth()
                .padding(96.dp), horizontalArrangement = Arrangement.Center
        ) {
            LoadingIndicator(Modifier.size(36.dp))
        }
    }

    AnimatedExpandDialog(
        modifyExpanded,
        addButtonRect,
        rootSize,
        onDismissRequest = { modifyExpanded = false },
        titleText = "修改 authorization",
        text = {
            Column {
                OutlinedTextField(authorization, {
                    authorization = it
                    getDetails(authorization)
                }, placeholder = { Text("Bearer") })
                val lastRefreshTime = pref.getLong("lastRefresh", 0)
                if (lastRefreshTime > 0) {
                    Text(
                        "上次刷新: ${
                            formatterFull.format(
                                Instant.ofEpochMilli(lastRefreshTime)
                            )
                        }",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (id.isNotEmpty()) {
                    Text(
                        "账号: $id",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (expireTime > 0) {
                    Text(
                        "失效时间: ${formatterFull.format(Instant.ofEpochMilli(expireTime * 1000))}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton({
                pref.edit {
                    putString("authorization", authorization)
                    modifyExpanded = false
                    load = !load
                }
            }) { Text("确认") }
        },
        dismissButton = { TextButton({ modifyExpanded = false }) { Text("取消") } })
}