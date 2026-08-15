package com.example.digitalwellbeing.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.digitalwellbeing.MainActivity
import com.example.digitalwellbeing.R
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale

/**
 * 共享期间常驻的前台服务：
 * - 启动一个局域网 HTTP 服务，供对方查询使用数据
 * - 始终显示一条不可清除的通知，明确告知用户"正在共享"，防止被在不知情的情况下共享
 */
class ShareForegroundService : Service() {

    private var httpServer: UsageHttpServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())

        if (httpServer == null) {
            httpServer = UsageHttpServer(applicationContext).also { it.start() }
        }

        isRunning = true
        return START_STICKY
    }

    override fun onDestroy() {
        httpServer?.stop()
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

        val ip = Companion.getLocalIpAddress() ?: "未知"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("正在共享手机使用数据")
            .setContentText("局域网地址：$ip:${UsageHttpServer.DEFAULT_PORT}　点击返回 App 关闭共享")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true) // 不可被手动划掉，只能在 App 内关闭
            .setContentIntent(openAppIntent)
            .build()
    }

    private fun createChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID, "局域网共享状态", NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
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
            val intent = Intent(context, ShareForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ShareForegroundService::class.java))
        }

        /** 获取当前 WiFi 局域网 IP 地址，用于显示给用户告知对方 */
        fun getLocalIpAddress(): String? {
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces()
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
                // 获取失败时忽略，交给上层显示"未知"
            }
            return null
        }
    }
}
