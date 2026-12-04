package com.image.resizer.pixconverter.pixcompressor.app.adapters

import android.net.Uri
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ItemQueueFileBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.QueueFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import java.util.Locale

class QueueAdapter(
    private val items: MutableList<QueueFile>,
    private val onRemove: (QueueFile) -> Unit,
    private val onItemClick: ((QueueFile) -> Unit)? = null
) : RecyclerView.Adapter<QueueAdapter.ViewHolder>() {

    var activeUri: Uri? = null
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    inner class ViewHolder(private val binding: ItemQueueFileBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(file: QueueFile) {
            binding.ivThumbnail.load(file.uri) { crossfade(true) }
            binding.tvQueueFileName.text = file.name
            val ext = file.name.substringAfterLast('.', "").uppercase(Locale.US)
            binding.tvQueueSize.text = if (ext.isNotBlank() && ext.length <= 5) {
                "${FileUtils.formatSize(file.size)} · $ext"
            } else {
                FileUtils.formatSize(file.size)
            }

            val ctx = binding.root.context
            val isActive = file.uri == activeUri
            val strokeColor = if (isActive) {
                ContextCompat.getColor(ctx, R.color.brand_primary_500)
            } else {
                val tv = TypedValue()
                ctx.theme.resolveAttribute(R.attr.colorStroke, tv, true)
                tv.data
            }
            binding.cardQueueItem.strokeColor = strokeColor
            binding.cardQueueItem.strokeWidth = if (isActive) {
                (1.5f * ctx.resources.displayMetrics.density).toInt()
            } else {
                (1f * ctx.resources.displayMetrics.density).toInt()
            }

            val (label, color) = when (file.status) {
                QueueFile.Status.READY -> ctx.getString(R.string.status_ready) to
                        ContextCompat.getColor(ctx, R.color.brand_primary_500)
                QueueFile.Status.CURRENT -> ctx.getString(R.string.status_current) to
                        ContextCompat.getColor(ctx, R.color.status_orange)
                QueueFile.Status.DONE -> ctx.getString(R.string.status_done) to
                        ContextCompat.getColor(ctx, R.color.status_green)
                QueueFile.Status.ERROR -> ctx.getString(R.string.status_error) to
                        ContextCompat.getColor(ctx, R.color.status_red)
            }
            binding.tvQueueStatus.text = label
            binding.tvQueueStatus.setTextColor(color)

            binding.ivRemove.visibility = if (file.status == QueueFile.Status.CURRENT)
                android.view.View.INVISIBLE else android.view.View.VISIBLE

            binding.ivRemove.setOnClickListener { onRemove(file) }
            binding.cardQueueItem.setOnClickListener { onItemClick?.invoke(file) }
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
