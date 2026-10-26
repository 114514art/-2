package com.example.digitalwellbeing.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.example.digitalwellbeing.MainActivity
import com.example.digitalwellbeing.R
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * 共享期间常驻的前台服务：
 * - 启动一个局域网 HTTP 服务，供对方查询使用数据
 * - 始终显示一条不可清除的通知，明确告知用户"正在共享"，防止被在不知情的情况下共享
 */
class ShareForegroundService : Service() {

    private var httpServer: UsageHttpServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 前台服务启动失败（比如 Android 14 的后台启动限制）不能把进程直接崩掉，
        // 否则用户看到的是"点了共享，App 闪退"，完全不知道发生了什么
        try {
            startForeground(NOTIFICATION_ID, buildNotification())
        } catch (e: Exception) {
            Log.e(TAG, "startForeground 失败", e)
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        if (httpServer == null) {
            // NanoHTTPD.start() 会抛 IOException（端口被占用是最常见的情况），
            // 不捕获的话点"共享"直接崩溃，而且用户完全不知道是端口冲突
            try {
                httpServer = UsageHttpServer(applicationContext).also { it.start() }
            } catch (e: Exception) {
                Log.e(TAG, "局域网服务启动失败（端口 ${UsageHttpServer.DEFAULT_PORT} 可能被占用）", e)
                httpServer = null
                isRunning = false
                Toast.makeText(
                    this,
                    "共享启动失败：端口 ${UsageHttpServer.DEFAULT_PORT} 可能被其他程序占用",
                    Toast.LENGTH_LONG
                ).show()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        isRunning = true
        return START_STICKY
    }

    override fun onDestroy() {
        try {
            httpServer?.stop()
        } catch (e: Exception) {
            Log.e(TAG, "关闭局域网服务时出错", e)
        }
        httpServer = null
        isRunning = false
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        createChannelIfNeeded()

        val openAppIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val ip = getLocalIpAddress() ?: "未知"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("正在共享手机使用数据")
            .setContentText("局域网地址：$ip:${UsageHttpServer.DEFAULT_PORT}　点击返回 App 关闭共享")
            // 通知栏小图标必须是纯白单色，原来用的 ic_launcher_foreground 带颜色，
            // 系统只会取 alpha 通道，最后显示成一坨白色圆块
            .setSmallIcon(R.drawable.ic_stat_share)
            .setOngoing(true) // 不可被手动划掉，只能在 App 内关闭
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent)
            .build()
    }

    private fun createChannelIfNeeded() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID, "局域网共享状态", NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "ShareService"
        private const val CHANNEL_ID = "share_status_channel"
        private const val NOTIFICATION_ID = 1001

        /**
         * 共享服务是否正在运行（即常驻通知是否正在显示）。
         * AppBlockAccessibilityService 用它判断"当前是否处于受控状态"——
         * 共享一关，这个值立刻变 false，应用/时长限制随之失效。
         * 只是一个进程内标志，不涉及跨进程同步，服务和无障碍服务同进程运行即可。
         */
        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            // minSdk 26，startForegroundService 一定可用
            context.startForegroundService(Intent(context, ShareForegroundService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ShareForegroundService::class.java))
        }

        /** 获取当前 WiFi 局域网 IP 地址，用于显示给用户告知对方 */
        fun getLocalIpAddress(): String? {
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                while (interfaces.hasMoreElements()) {
                    val iface = interfaces.nextElement()
                    val addresses = iface.inetAddresses
                    while (addresses.hasMoreElements()) {
                        val addr = addresses.nextElement()
                        if (!addr.isLoopbackAddress && addr is Inet4Address) {
                            val ip = addr.hostAddress
                            if (ip != null && !ip.startsWith("127.")) {
                                return ip
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "获取局域网 IP 失败", e)
            }
            return null
        }
    }
}
