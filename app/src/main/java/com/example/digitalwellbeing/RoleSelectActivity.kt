package com.example.digitalwellbeing

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.digitalwellbeing.data.RoleStore
import com.example.digitalwellbeing.databinding.ActivityRoleSelectBinding

/** 启动页：进入主程序前先选择本次以什么身份使用 */
class RoleSelectActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRoleSelectBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRoleSelectBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 两张卡片的底色在布局里用主题容器色声明，这里只管点击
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
