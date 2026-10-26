package com.example.digitalwellbeing

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.example.digitalwellbeing.databinding.ItemAppUsageBinding
import com.example.digitalwellbeing.ui.Win10Tiles

/**
 * 应用磁贴列表（两列正方形磁贴）。
 *
 * 磁贴底色按包名从 Win10 强调色板里稳定取值；点击整块磁贴由外部弹操作菜单，
 * 磁贴内部不再塞按钮——这是 Win10 磁贴的做法，磁贴上只放信息和状态角标。
 *
 * @param onItemClick 点击磁贴的回调
 */
class AppUsageAdapter(
    private val onItemClick: (UsageDisplayItem) -> Unit
) : RecyclerView.Adapter<AppUsageAdapter.ViewHolder>() {

    private var items: List<UsageDisplayItem> = emptyList()

    inner class ViewHolder(val binding: ItemAppUsageBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAppUsageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        val holder = ViewHolder(binding)
        binding.root.setOnClickListener {
            val position = holder.bindingAdapterPosition
            if (position != RecyclerView.NO_POSITION) onItemClick(items[position])
        }
        return holder
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val b = holder.binding
        val context = b.root.context

        // 磁贴底色：同一个包名永远同一个颜色
        b.root.background = Win10Tiles.filledTile(
            context, Win10Tiles.colorForKey(context, item.packageName)
        )

        b.tvAppLabel.text = item.appLabel
        b.tvUsageTime.text = Win10Tiles.formatDuration(item.usageMillis)

        when {
            item.iconBitmap != null -> b.ivAppIcon.setImageBitmap(item.iconBitmap)
            item.iconDrawable != null -> b.ivAppIcon.setImageDrawable(item.iconDrawable)
            else -> b.ivAppIcon.setImageResource(R.mipmap.ic_launcher)
        }

        // 右上角状态角标：限制状态优先于隐私排除
        when {
            item.isBlocked -> {
                b.tvTileBadge.visibility = View.VISIBLE
                b.tvTileBadge.text = "已限制"
            }
            item.isPrivacyExcluded -> {
                b.tvTileBadge.visibility = View.VISIBLE
                b.tvTileBadge.text = "已排除"
            }
            else -> b.tvTileBadge.visibility = View.GONE
        }

        // "对方看到"的覆盖时长只在有覆盖时显示
        val overrideMillis = item.shareOverrideMillis
        if (overrideMillis != null) {
            b.tvShareOverride.visibility = View.VISIBLE
            b.tvShareOverride.text = "对方看到：${Win10Tiles.formatDuration(overrideMillis)}"
        } else {
            b.tvShareOverride.visibility = View.GONE
        }
    }

    override fun getItemCount(): Int = items.size

    /** 用 DiffUtil 局部刷新，避免整列表重建导致磁贴闪烁 */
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
