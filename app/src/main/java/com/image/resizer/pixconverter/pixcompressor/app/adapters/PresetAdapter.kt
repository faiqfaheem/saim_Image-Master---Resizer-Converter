package com.image.resizer.pixconverter.pixcompressor.app.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ItemPresetBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.ImageResizer

/**
 * Adapter for resolution presets in the Resizer screen.
 */
class PresetAdapter(
    private val presets: List<ImageResizer.ResolutionPreset>,
    private val onPresetClick: (ImageResizer.ResolutionPreset) -> Unit
) : RecyclerView.Adapter<PresetAdapter.ViewHolder>() {

    private var selectedPosition = -1

    inner class ViewHolder(private val binding: ItemPresetBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(preset: ImageResizer.ResolutionPreset, isSelected: Boolean) {
            binding.tvPresetName.text = preset.label
            binding.root.isSelected = isSelected
            binding.root.setOnClickListener {
                val prev = selectedPosition
                selectedPosition = adapterPosition
                notifyItemChanged(prev)
                notifyItemChanged(selectedPosition)
                onPresetClick(preset)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemPresetBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(presets[position], position == selectedPosition)
    }

    override fun getItemCount() = presets.size
}
