package com.image.resizer.pixconverter.pixcompressor.app.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ItemToolBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.ToolItem

class ToolsAdapter(
    private val onToolClick: (ToolItem) -> Unit
) : ListAdapter<ToolItem, ToolsAdapter.ToolViewHolder>(DiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ToolViewHolder {
        val binding = ItemToolBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ToolViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ToolViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ToolViewHolder(
        private val binding: ItemToolBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ToolItem) {
            val context = binding.root.context
            val accentColor = ContextCompat.getColor(context, item.accentColorRes)
            val iconBgColor = ContextCompat.getColor(context, item.iconBgColorRes)

            binding.ivToolIcon.setImageResource(item.iconRes)
            ImageViewCompat.setImageTintList(
                binding.ivToolIcon,
                ColorStateList.valueOf(accentColor)
            )
            ViewCompat.setBackgroundTintList(
                binding.iconBg,
                ColorStateList.valueOf(iconBgColor)
            )
            binding.tvToolTitle.setText(item.titleRes)
            binding.tvToolSubtitle.setText(item.subTitleRes)
            binding.root.setOnClickListener { onToolClick(item) }
        }
    }

    private class DiffCallback : DiffUtil.ItemCallback<ToolItem>() {
        override fun areItemsTheSame(oldItem: ToolItem, newItem: ToolItem) =
            oldItem.navActionId == newItem.navActionId

        override fun areContentsTheSame(oldItem: ToolItem, newItem: ToolItem) =
            oldItem == newItem
    }
}
