package com.image.resizer.pixconverter.pixcompressor.app.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ItemQueueFileBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.QueueFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils

class QueueAdapter(
    private val items: MutableList<QueueFile>,
    private val onRemove: (QueueFile) -> Unit
) : RecyclerView.Adapter<QueueAdapter.ViewHolder>() {

    inner class ViewHolder(private val binding: ItemQueueFileBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(file: QueueFile) {
            binding.ivThumbnail.load(file.uri) { crossfade(true) }
            binding.tvQueueFileName.text = file.name
            binding.tvQueueSize.text = FileUtils.formatSize(file.size)

            val ctx = binding.root.context

            // Status badge text + color
            val (label, color) = when (file.status) {
                QueueFile.Status.READY -> ctx.getString(R.string.status_ready) to
                        ContextCompat.getColor(ctx, R.color.primary_blue)
                QueueFile.Status.CURRENT -> ctx.getString(R.string.status_current) to
                        ContextCompat.getColor(ctx, R.color.status_orange)
                QueueFile.Status.DONE -> ctx.getString(R.string.status_done) to
                        ContextCompat.getColor(ctx, R.color.status_green)
                QueueFile.Status.ERROR -> ctx.getString(R.string.status_error) to
                        ContextCompat.getColor(ctx, R.color.status_red)
            }
            binding.tvQueueStatus.text = label
            binding.tvQueueStatus.setTextColor(color)

            // Hide remove button when processing
            binding.ivRemove.visibility = if (file.status == QueueFile.Status.CURRENT)
                android.view.View.INVISIBLE else android.view.View.VISIBLE

            binding.ivRemove.setOnClickListener { onRemove(file) }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemQueueFileBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount() = items.size
}