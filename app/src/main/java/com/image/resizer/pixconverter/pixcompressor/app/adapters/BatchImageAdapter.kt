package com.image.resizer.pixconverter.pixcompressor.app.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.models.QueueFile

class BatchImageAdapter(
    private val items: MutableList<QueueFile>,
    private val onRemove: (QueueFile) -> Unit
) : RecyclerView.Adapter<BatchImageAdapter.ViewHolder>() {

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val ivThumb: ImageView = itemView.findViewById(R.id.ivBatchThumb)
        val ivRemove: View = itemView.findViewById(R.id.ivBatchRemove)
        val statusDot: View = itemView.findViewById(R.id.viewStatusDot)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_batch_image, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val file = items[position]
        holder.ivThumb.load(file.uri) { crossfade(true) }

        val dotColor = when (file.status) {
            QueueFile.Status.READY -> android.graphics.Color.TRANSPARENT
            QueueFile.Status.CURRENT -> ContextCompat.getColor(holder.itemView.context, R.color.status_orange)
            QueueFile.Status.DONE -> ContextCompat.getColor(holder.itemView.context, R.color.status_green)
            QueueFile.Status.ERROR -> ContextCompat.getColor(holder.itemView.context, R.color.status_red)
        }
        holder.statusDot.setBackgroundColor(dotColor)
        holder.ivRemove.visibility = if (file.status == QueueFile.Status.CURRENT)
            View.GONE else View.VISIBLE
        holder.ivRemove.setOnClickListener { onRemove(file) }
    }

    override fun getItemCount() = items.size
}