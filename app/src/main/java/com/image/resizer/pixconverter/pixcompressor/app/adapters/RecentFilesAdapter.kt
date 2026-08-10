package com.image.resizer.pixconverter.pixcompressor.app.adapters

import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ItemRecentFileBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils

class RecentFilesAdapter(
    private val onShare: (RecentFile) -> Unit, private val onDelete: (RecentFile) -> Unit,
    private val onClick: (RecentFile) -> Unit
) : ListAdapter<RecentFile, RecentFilesAdapter.ViewHolder>(DIFF) {

    inner class ViewHolder(val binding: ItemRecentFileBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(
            ItemRecentFileBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        )
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val file = getItem(position)
        with(holder.binding) {
            val uri = file.uri.toUri()
            ivThumb.load(uri) {
                crossfade(true)
                error(R.drawable.ic_image_placeholder)
            }

            tvFileName.text = file.name
            tvFileInfo.text = buildString {
                append(FileUtils.formatSize(file.processedSize))
                if (file.isSmaller) {
                    append(" · −${file.savedPercent}%")
                }
            }

            tvOperationType.text = file.operationLabel
            tvDate.text = FileUtils.getRelativeTime(file.dateProcessed)

            if (file.isSmaller && file.savedBytes > 0) {
                tvSaved.text = root.context.getString(
                    R.string.saved_percent, file.savedPercent
                )
                tvSaved.visibility = View.VISIBLE
            } else {
                tvSaved.visibility = View.GONE
            }
            btnShare.setOnClickListener { onShare(file) }
            btnDelete.setOnClickListener { onDelete(file) }
            root.setOnClickListener { onClick(file) }
        }
    }

    companion object {
        val DIFF = object : DiffUtil.ItemCallback<RecentFile>() {
            override fun areItemsTheSame(a: RecentFile, b: RecentFile) = a.id == b.id
            override fun areContentsTheSame(a: RecentFile, b: RecentFile) = a == b
        }
    }
}