package com.image.resizer.pixconverter.pixcompressor.app.adapters

import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.google.android.material.card.MaterialCardView
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.models.QueueFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils

class BatchImageAdapter(
    private val items: MutableList<QueueFile>,
    private val onRemove: (QueueFile) -> Unit,
    private val onInspect: ((QueueFile) -> Unit)? = null
) : RecyclerView.Adapter<BatchImageAdapter.ViewHolder>() {

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val card: MaterialCardView = itemView.findViewById(R.id.cardBatchThumb)
        val ivThumb: ImageView = itemView.findViewById(R.id.ivBatchThumb)
        val ivRemove: View = itemView.findViewById(R.id.ivBatchRemove)
        val statusDot: View = itemView.findViewById(R.id.viewStatusDot)
        val tvSize: TextView = itemView.findViewById(R.id.tvBatchSize)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_batch_image, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val file = items[position]
        val ctx = holder.itemView.context
        val displayUri = if (file.status == QueueFile.Status.DONE && file.outputUri != null) {
            file.outputUri!!
        } else {
            file.uri
        }
        holder.ivThumb.load(displayUri) { crossfade(true) }

        val sizeBytes = if (file.status == QueueFile.Status.DONE && file.processedSize > 0L) {
            file.processedSize
        } else {
            file.size
        }
        holder.tvSize.text = FileUtils.formatSize(sizeBytes)

        val (dotColor, strokeColor) = when (file.status) {
            QueueFile.Status.READY -> null to resolveStroke(ctx)
            QueueFile.Status.CURRENT -> ContextCompat.getColor(ctx, R.color.status_orange) to
                ContextCompat.getColor(ctx, R.color.status_orange)
            QueueFile.Status.DONE -> ContextCompat.getColor(ctx, R.color.status_green) to
                ContextCompat.getColor(ctx, R.color.status_green)
            QueueFile.Status.ERROR -> ContextCompat.getColor(ctx, R.color.status_red) to
                ContextCompat.getColor(ctx, R.color.status_red)
        }

        if (dotColor != null) {
            holder.statusDot.visibility = View.VISIBLE
            holder.statusDot.backgroundTintList = ColorStateList.valueOf(dotColor)
        } else {
            holder.statusDot.visibility = View.GONE
        }
        holder.card.strokeColor = strokeColor
        holder.card.strokeWidth = if (file.status == QueueFile.Status.READY) {
            (1f * ctx.resources.displayMetrics.density).toInt()
        } else {
            (2f * ctx.resources.displayMetrics.density).toInt()
        }

        holder.ivRemove.visibility = if (file.status == QueueFile.Status.CURRENT)
            View.GONE else View.VISIBLE
        holder.ivRemove.setOnClickListener { onRemove(file) }
        holder.card.setOnClickListener { onInspect?.invoke(file) }
    }

    private fun resolveStroke(ctx: android.content.Context): Int {
        val tv = TypedValue()
        ctx.theme.resolveAttribute(R.attr.colorStroke, tv, true)
        return tv.data
    }

    override fun getItemCount() = items.size
}
