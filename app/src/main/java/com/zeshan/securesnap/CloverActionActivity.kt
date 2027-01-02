package com.zeshan.securesnap

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.ResultReceiver
import android.widget.Toast
import kotlinx.coroutines.*

// Cross-app contract and regression checks: CloverKey联动维护.md
class CloverActionActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private fun trustedCaller(): Boolean {
        if (Build.VERSION.SDK_INT < 35) return false
        return runCatching {
            val pkg = "dev.flowplus.onekey"
            val uid = packageManager.getPackageUid(pkg, 0)
            launchedFromPackage == pkg && launchedFromUid == uid &&
                (packageManager.checkSignatures(packageName, pkg) == PackageManager.SIGNATURE_MATCH ||
                    packageManager.hasSigningCertificate(pkg, CLOVER_CERT, PackageManager.CERT_INPUT_SHA256))
        }.getOrDefault(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < 35 || savedInstanceState != null || !trustedCaller() || !unlocked(this)) {
            finish()
            return
        }
        val mode = when (intent.action) {
            "app.mikun.snapplus.clover.PIN_LATEST", "app.mikun.snapplus.clover.PIN_PICKER" -> null
            "app.mikun.snapplus.clover.SHOT" -> CaptureMode.SHOT
            "app.mikun.snapplus.clover.LONG" -> CaptureMode.LONG
            "app.mikun.snapplus.clover.VIDEO" -> CaptureMode.VIDEO
            "app.mikun.snapplus.clover.DEFAULT" -> if (Recorder.state == Recorder.State.Idle)
                CaptureMode.get(this) else CaptureMode.VIDEO
            else -> { finish(); return }
        }
        // Reject malformed cross-process extras without crashing or starting a capture.
        val receipt = runCatching {
            intent.getParcelableExtra("receipt", ResultReceiver::class.java)
        }.getOrElse { finish(); return }
        receipt?.send(1, null)
        val app = applicationContext
        if (mode == CaptureMode.VIDEO && Recorder.state != Recorder.State.Idle) {
            if (Recorder.state != Recorder.State.Finishing) Recorder.stop(app)
            else notifyUser(app, "录屏正在保存")
            finish()
            return
        }
        if (LongScroll.running || RegionPin.active) {
            notifyUser(app, "请先完成当前长截屏或贴图")
            finish()
            return
        }
        if (mode == null) {
            if (intent.action == "app.mikun.snapplus.clover.PIN_PICKER") {
                runCatching { startActivity(launchPin(this)) }.onFailure { notifyUser(app, "无法打开自定义贴图") }
                finish()
                return
            }
            if (!LatestPin.enabled(app) || !android.provider.Settings.canDrawOverlays(app)) {
                notifyUser(app, "请允许 SnapPlus 悬浮窗，并在「快捷 → 四叶键贴最新图片」开启照片权限")
                finish()
                return
            }
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { LatestPin.find(app) } }
                if (unlocked(app) && LatestPin.enabled(app) && !RegionPin.active && !LongScroll.running) {
                    val uri = result.getOrNull()
                    when {
                        result.isFailure -> notifyUser(app, "读取相册失败，请检查照片权限")
                        uri == null -> notifyUser(app, "本地相册暂无图片")
                        else -> PicturePin.pin(app, uri)
                    }
                }
                finish()
            }
            return
        }
        // Wait briefly for a cold helper, never wait for permission or trigger a delayed retry.
        scope.launch {
            var attempts = 0
            while (SnapClient.status() != SnapClient.Status.Ready && attempts++ < 12) delay(100)
            if (!unlocked(app)) { finish(); return@launch }
            when (SnapClient.status()) {
                SnapClient.Status.NotRunning -> notifyUser(app, "请在 SnapPlus 启动截屏服务")
                SnapClient.Status.NeedsPermission -> notifyUser(app, "请先在 SnapPlus 完成授权")
                SnapClient.Status.Ready -> when {
                    mode == CaptureMode.VIDEO -> Recorder.start(app)
                    mode == CaptureMode.LONG && !android.provider.Settings.canDrawOverlays(app) ->
                        notifyUser(app, "长截屏需要为 SnapPlus 开启悬浮窗权限")
                    else -> {
                        // Let the transparent activity disappear before capturing the original app.
                        val scroll = mode == CaptureMode.LONG
                        shots.launch {
                            delay(210)
                            if (unlocked(app)) Take.now(app, "clover", scroll = scroll)
                        }
                    }
                }
            }
            finish()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        val shots = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val CLOVER_CERT = "7be7e2fe97d720230b88a0727d56d24e802d2482b6499f626713eed6de367938"
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        fun unlocked(c: Context) = c.getSystemService(PowerManager::class.java).isInteractive &&
            !c.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        fun notifyUser(c: Context, text: String) = Toast.makeText(c, text, Toast.LENGTH_LONG).show()
    }
}
