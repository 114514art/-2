package com.example.digitalwellbeing

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.digitalwellbeing.databinding.ItemMainHeaderBinding
import com.google.android.material.card.MaterialCardView
import com.google.android.material.R as MaterialR
import com.example.digitalwellbeing.ui.Tiles

/**
 * 头部（今日总时长主卡片 + 四个快捷入口 + 状态信息卡 + 分组标题）。
 *
 * 做成 RecyclerView 的一项（跨两列），整个卡片区可以一起滚动。
 * 状态通过 [State] 一次性提交，界面只负责渲染。
 */
class MainHeaderAdapter(
    private val onTotalClick: () -> Unit,
    private val onGrantPermission: () -> Unit,
    private val onTileClick: (Tile) -> Unit
) : RecyclerView.Adapter<MainHeaderAdapter.ViewHolder>() {

    /** 四个快捷入口 */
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

    // 第一次提交必须真正渲染一次（初始 State 与默认值相同，不能因为相等就跳过）
    private var bound = false

    inner class ViewHolder(val binding: ItemMainHeaderBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemMainHeaderBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        val holder = ViewHolder(binding)
        // 注意：这里不能再调 setIsRecyclable(false)。禁用回收后 RecyclerView 在
        // notifyItemChanged 时无法复用旧 ViewHolder，会同时保留新旧两份头部视图，
        // 表现为"上方菜单叠在下方应用卡片上"，要滑动一下才消失。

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
        // 状态没变就不刷新：renderHeader 会被频繁调用，多余的通知会让 RecyclerView
        // 反复重建头部，既浪费又容易出现视图重叠
        if (bound && newState == state) return
        state = newState
        bound = true
        notifyItemChanged(0)
    }

    private fun render(b: ItemMainHeaderBinding) {
        val ctx = b.root.context

        // 权限提示卡
        b.layoutPermissionHint.visibility =
            if (state.permissionGranted) View.GONE else View.VISIBLE

        b.tvTotalUsage.text = state.totalText

        applyTile(
            b.tileShare, b.badgeShare, b.ivShareTile, b.tvShareTile,
            active = state.shareOn,
            text = if (state.shareOn) "共享中" else "共享"
        )
        applyTile(
            b.tilePassword, b.badgePassword, b.ivPasswordTile, b.tvPasswordTile,
            active = state.passwordSet,
            text = if (state.passwordSet) "已设密码" else "设密码"
        )
        applyTile(
            b.tileAccessibility, b.badgeAccessibility, b.ivAccessibilityTile, b.tvAccessibilityTile,
            active = state.accessibilityOn,
            text = if (state.accessibilityOn) "无障碍开" else "无障碍"
        )
        applyTile(
            b.tileBattery, b.badgeBattery, b.ivBatteryTile, b.tvBatteryTile,
            active = state.batteryOk,
            text = if (state.batteryOk) "已优化" else "电池"
        )

        b.tvShareStatus.text = state.shareStatus
        b.tvBlockStatus.text = state.blockStatus
        b.tvAppCount.text = "共 ${state.appCount} 个"
        b.tvEmpty.visibility = if (state.empty) View.VISIBLE else View.GONE
    }

    /**
     * 快捷入口"点亮/熄灭"的统一处理：
     * 激活 → 主色容器卡片 + 主色图标徽标 + 主色容器上的文字
     * 未激活 → 表面容器卡片 + 高一档表面徽标 + 次级文字
     */
    private fun applyTile(
        container: MaterialCardView,
        badge: MaterialCardView,
        icon: ImageView,
        label: TextView,
        active: Boolean,
        text: String
    ) {
        val ctx = container.context
        if (active) {
            container.setCardBackgroundColor(Tiles.themeColor(ctx, MaterialR.attr.colorPrimaryContainer))
            badge.setCardBackgroundColor(Tiles.themeColor(ctx, MaterialR.attr.colorPrimary))
            icon.imageTintList =
                ColorStateList.valueOf(Tiles.themeColor(ctx, MaterialR.attr.colorOnPrimary))
            label.setTextColor(Tiles.themeColor(ctx, MaterialR.attr.colorOnPrimaryContainer))
        } else {
            container.setCardBackgroundColor(Tiles.themeColor(ctx, MaterialR.attr.colorSurfaceContainer))
            badge.setCardBackgroundColor(
                Tiles.themeColor(ctx, MaterialR.attr.colorSurfaceContainerHighest)
            )
            icon.imageTintList =
                ColorStateList.valueOf(Tiles.themeColor(ctx, MaterialR.attr.colorOnSurfaceVariant))
            label.setTextColor(Tiles.themeColor(ctx, MaterialR.attr.colorOnSurfaceVariant))
        }
        label.text = text
    }
}
