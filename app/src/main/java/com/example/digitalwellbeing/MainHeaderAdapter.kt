package com.example.digitalwellbeing

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.digitalwellbeing.databinding.ItemMainHeaderBinding
import com.example.digitalwellbeing.ui.Win10Tiles

/**
 * 磁贴区头部（今日总时长宽磁贴 + 四个快捷小磁贴 + 状态行 + 分组标题）。
 *
 * 做成 RecyclerView 的一项（跨两列），好处是整个磁贴区可以一起滚动，
 * 不会像原来那样把管理面板钉在屏幕底部占掉一半空间。
 *
 * 状态通过 [State] 一次性提交，界面只负责渲染，避免 Activity 里到处直接改 View。
 */
class MainHeaderAdapter(
    private val onTotalClick: () -> Unit,
    private val onGrantPermission: () -> Unit,
    private val onTileClick: (Tile) -> Unit
) : RecyclerView.Adapter<MainHeaderAdapter.ViewHolder>() {

    /** 四个快捷磁贴 */
    enum class Tile { SHARE, PASSWORD, ACCESSIBILITY, BATTERY }

    data class State(
        val totalText: String = "0分钟",
        val permissionGranted: Boolean = false,
        val shareOn: Boolean = false,
        val passwordSet: Boolean = false,
        val accessibilityOn: Boolean = false,
        val batteryOk: Boolean = false,
        val shareStatus: String = "局域网共享：未开启",
        val blockStatus: String = "应用限制：未设置",
        val appCount: Int = 0,
        val empty: Boolean = false
    )

    private var state = State()

    inner class ViewHolder(val binding: ItemMainHeaderBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemMainHeaderBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        val holder = ViewHolder(binding)
        // 头部只有一项，禁掉复用，保证内部状态（点击态等）稳定
        holder.setIsRecyclable(false)

        binding.tileTotal.setOnClickListener { onTotalClick() }
        binding.btnGrantPermission.setOnClickListener { onGrantPermission() }
        binding.tileShare.setOnClickListener { onTileClick(Tile.SHARE) }
        binding.tilePassword.setOnClickListener { onTileClick(Tile.PASSWORD) }
        binding.tileAccessibility.setOnClickListener { onTileClick(Tile.ACCESSIBILITY) }
        binding.tileBattery.setOnClickListener { onTileClick(Tile.BATTERY) }
        return holder
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        render(holder.binding)
    }

    override fun getItemCount(): Int = 1

    fun submit(newState: State) {
        state = newState
        notifyItemChanged(0)
    }

    private fun render(b: ItemMainHeaderBinding) {
        val ctx = b.root.context

        // 权限提示条
        b.layoutPermissionHint.visibility =
            if (state.permissionGranted) View.GONE else View.VISIBLE

        // 今日总时长：固定用 Win10 强调蓝，作为整页的主视觉
        b.tileTotal.background =
            Win10Tiles.filledTile(ctx, ContextCompat.getColor(ctx, R.color.purple_500))
        b.tvTotalUsage.text = state.totalText

        applyTile(
            b.tileShare, b.ivShareTile, b.tvShareTile,
            active = state.shareOn,
            colorRes = R.color.tile_blue,
            text = if (state.shareOn) "共享中" else "共享"
        )
        applyTile(
            b.tilePassword, b.ivPasswordTile, b.tvPasswordTile,
            active = state.passwordSet,
            colorRes = R.color.tile_teal,
            text = if (state.passwordSet) "已设密码" else "设密码"
        )
        applyTile(
            b.tileAccessibility, b.ivAccessibilityTile, b.tvAccessibilityTile,
            active = state.accessibilityOn,
            colorRes = R.color.tile_green,
            text = if (state.accessibilityOn) "无障碍开" else "无障碍"
        )
        applyTile(
            b.tileBattery, b.ivBatteryTile, b.tvBatteryTile,
            active = state.batteryOk,
            colorRes = R.color.tile_orange,
            text = if (state.batteryOk) "已优化" else "电池"
        )

        b.tvShareStatus.text = state.shareStatus
        b.tvBlockStatus.text = state.blockStatus
        b.tvAppCount.text = "共 ${state.appCount} 个"
        b.tvEmpty.visibility = if (state.empty) View.VISIBLE else View.GONE
    }

    /**
     * 磁贴"点亮/熄灭"的统一处理：
     * 激活 → 纯色底 + 白色图标文字（Win10 里"正在使用"的磁贴）
     * 未激活 → 深灰底 + 细描边 + 灰色图标文字（Win10 里"关闭"的方块）
     */
    private fun applyTile(
        container: View,
        icon: ImageView,
        label: TextView,
        active: Boolean,
        colorRes: Int,
        text: String
    ) {
        val ctx = container.context
        if (active) {
            container.background = Win10Tiles.filledTile(ctx, ContextCompat.getColor(ctx, colorRes))
            icon.imageTintList = ColorStateList.valueOf(Color.WHITE)
            label.setTextColor(Color.WHITE)
        } else {
            container.background = Win10Tiles.outlineTile(ctx)
            val dim = ContextCompat.getColor(ctx, R.color.miuix_text_secondary)
            icon.imageTintList = ColorStateList.valueOf(dim)
            label.setTextColor(dim)
        }
        label.text = text
    }
}
