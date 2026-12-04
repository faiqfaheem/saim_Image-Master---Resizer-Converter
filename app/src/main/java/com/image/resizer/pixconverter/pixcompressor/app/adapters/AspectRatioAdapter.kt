package com.image.resizer.pixconverter.pixcompressor.app.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ItemAspectRatioBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.AspectRatioModel

class AspectRatioAdapter(
    private val ratios: List<AspectRatioModel>,
    private val onRatioClick: (AspectRatioModel) -> Unit
) : RecyclerView.Adapter<AspectRatioAdapter.ViewHolder>() {

    private var selectedPosition = 0

    inner class ViewHolder(private val binding: ItemAspectRatioBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(ratio: AspectRatioModel, isSelected: Boolean) {
            binding.tvRatioLabel.text = ratio.label
            binding.tvRatioDescription.text = ratio.description
            binding.root.isSelected = isSelected
            binding.root.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
                val prev = selectedPosition
                selectedPosition = pos
                notifyItemChanged(prev)
                notifyItemChanged(selectedPosition)
                onRatioClick(ratio)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding =
            ItemAspectRatioBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(ratios[position], position == selectedPosition)
    }

    override fun getItemCount() = ratios.size
}
