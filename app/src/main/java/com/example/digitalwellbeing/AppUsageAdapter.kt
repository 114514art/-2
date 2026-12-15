package com.example.digitalwellbeing

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.example.digitalwellbeing.databinding.ItemAppUsageBinding
import com.example.digitalwellbeing.ui.Tiles
import com.google.android.material.R as MaterialR

/**
 * 应用卡片列表（两列正方形卡片）。
 *
 * 卡片底色按包名从色调容器里稳定取值；点击整块卡片由外部弹操作菜单，
 * 卡片内部不再塞按钮，只放信息和状态角标。
 *
 * @param onItemClick 点击卡片的回调；为 null 时卡片不可点（受控方主页没有可配置项）
 */
class AppUsageAdapter(
    private val onItemClick: ((UsageDisplayItem) -> Unit)? = null
) : RecyclerView.Adapter<AppUsageAdapter.ViewHolder>() {

    private var items: List<UsageDisplayItem> = emptyList()

    inner class ViewHolder(val binding: ItemAppUsageBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAppUsageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        val holder = ViewHolder(binding)
        val click = onItemClick
        if (click != null) {
            binding.root.setOnClickListener {
                val position = holder.bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) click(items[position])
            }
        } else {
            binding.root.isClickable = false
            binding.root.isFocusable = false
        }
        return holder
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val b = holder.binding
        val context = b.root.context

        // 卡片底色：所有应用统一使用主题表面容器色
        b.root.setCardBackgroundColor(
            Tiles.themeColor(context, MaterialR.attr.colorSurfaceContainer)
        )

        b.tvAppLabel.text = item.appLabel
        b.tvUsageTime.text = Tiles.formatDuration(item.usageMillis)

        when {
            item.iconBitmap != null -> b.ivAppIcon.setImageBitmap(item.iconBitmap)
            item.iconDrawable != null -> b.ivAppIcon.setImageDrawable(item.iconDrawable)
            else -> b.ivAppIcon.setImageResource(R.mipmap.ic_launcher)
        }

        // 右上角状态角标：仅"已限制"
        if (item.isBlocked) {
            b.tvTileBadge.visibility = View.VISIBLE
            b.tvTileBadge.text = "已限制"
            b.tvTileBadge.backgroundTintList = ColorStateList.valueOf(
                Tiles.themeColor(context, MaterialR.attr.colorErrorContainer)
            )
            b.tvTileBadge.setTextColor(
                Tiles.themeColor(context, MaterialR.attr.colorOnErrorContainer)
            )
        } else {
            b.tvTileBadge.visibility = View.GONE
        }
    }

    override fun getItemCount(): Int = items.size

    /** 用 DiffUtil 局部刷新，避免整列表重建导致卡片闪烁 */
    fun submit(newItems: List<UsageDisplayItem>) {
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = items.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean =
                items[oldPos].packageName == newItems[newPos].packageName

            override fun areContentsTheSame(oldPos: Int, newPos: Int): Boolean =
                items[oldPos] == newItems[newPos]
        })
        items = newItems
        diff.dispatchUpdatesTo(this)
    }
}
