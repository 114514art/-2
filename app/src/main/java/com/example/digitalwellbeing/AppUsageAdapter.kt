package com.example.digitalwellbeing

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.digitalwellbeing.databinding.ItemAppUsageBinding
import java.util.concurrent.TimeUnit

/**
 * @param onToggleBlock 点击"限制/取消限制"按钮时的回调，传 null 表示不显示该按钮
 *        （比如 MainActivity 展示本机自己的使用情况时，就不需要这个按钮）。
 */
class AppUsageAdapter(
    private var items: List<UsageDisplayItem>,
    private val onToggleBlock: ((packageName: String) -> Unit)? = null
) : RecyclerView.Adapter<AppUsageAdapter.ViewHolder>() {

    inner class ViewHolder(val binding: ItemAppUsageBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAppUsageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        holder.binding.tvAppLabel.text = item.appLabel
        holder.binding.tvUsageTime.text = formatDuration(item.usageMillis)

        when {
            item.iconBitmap != null -> holder.binding.ivAppIcon.setImageBitmap(item.iconBitmap)
            item.iconDrawable != null -> holder.binding.ivAppIcon.setImageDrawable(item.iconDrawable)
            else -> holder.binding.ivAppIcon.setImageResource(R.mipmap.ic_launcher)
        }

        val btn = holder.binding.btnToggleBlock
        if (onToggleBlock == null) {
            btn.visibility = android.view.View.GONE
        } else {
            btn.visibility = android.view.View.VISIBLE
            if (item.isBlocked) {
                btn.text = "已限制"
                btn.setTextColor(ContextCompat.getColor(btn.context, R.color.block_active))
            } else {
                btn.text = "限制"
                btn.setTextColor(ContextCompat.getColor(btn.context, R.color.block_inactive))
            }
            btn.setOnClickListener { onToggleBlock.invoke(item.packageName) }
        }
    }

    override fun getItemCount(): Int = items.size

    fun updateData(newItems: List<UsageDisplayItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    private fun formatDuration(millis: Long): String {
        val hours = TimeUnit.MILLISECONDS.toHours(millis)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(millis) % 60
        return when {
            hours > 0 -> "${hours}小时${minutes}分钟"
            minutes > 0 -> "${minutes}分钟"
            else -> "不到1分钟"
        }
    }
}
