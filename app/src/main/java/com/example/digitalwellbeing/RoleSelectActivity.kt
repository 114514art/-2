package com.example.digitalwellbeing

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.digitalwellbeing.data.RoleStore
import com.example.digitalwellbeing.databinding.ActivityRoleSelectBinding
import com.example.digitalwellbeing.ui.Win10Tiles

/** 启动页：进入主程序前先选择本次以什么身份使用 */
class RoleSelectActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRoleSelectBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRoleSelectBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 两块大磁贴各自一个 Win10 强调色，一眼能区分两种身份
        binding.btnRoleMonitor.background =
            Win10Tiles.filledTile(this, ContextCompat.getColor(this, R.color.tile_blue))
        binding.btnRoleControlled.background =
            Win10Tiles.filledTile(this, ContextCompat.getColor(this, R.color.tile_teal))

        binding.btnRoleMonitor.setOnClickListener {
            enterRole(RoleStore.ROLE_MONITOR)
        }
        binding.btnRoleControlled.setOnClickListener {
            enterRole(RoleStore.ROLE_CONTROLLED)
        }
    }

    private fun enterRole(role: String) {
        RoleStore.save(this, role)
        val target = if (role == RoleStore.ROLE_MONITOR) {
            ViewerActivity::class.java
        } else {
            MainActivity::class.java
        }
        startActivity(Intent(this, target))
        finish()
    }
}
