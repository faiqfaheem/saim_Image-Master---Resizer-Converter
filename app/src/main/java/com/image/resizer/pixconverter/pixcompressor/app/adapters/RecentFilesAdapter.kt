package com.image.resizer.pixconverter.pixcompressor.app.adapters

import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.ads.AdHelper
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ItemNativeAdSmallBinding
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ItemRecentFileBinding
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ItemRecentFileGridBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils

class RecentFilesAdapter(
    private val onShare: (RecentFile) -> Unit,
    private val onDelete: (RecentFile) -> Unit,
    private val onClick: (RecentFile) -> Unit,
    private val onLongClick: (RecentFile) -> Unit = {},
    private val adPosition: Int = DEFAULT_AD_POSITION
) : ListAdapter<RecentFilesAdapter.Row, RecyclerView.ViewHolder>(DIFF) {

    sealed interface Row {
        data class FileItem(val file: RecentFile) : Row
        data class Ad(val token: Int) : Row
    }

    var isGridMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                notifyDataSetChanged()
            }
        }

    private var selectedIds: Set<Long> = emptySet()
    private var filesList: List<RecentFile> = emptyList()
    private var nativeAd: NativeAd? = null
    private var adToken: Int = 0

    fun setSelection(ids: Set<Long>) {
        if (selectedIds != ids) {
            selectedIds = ids
            notifyDataSetChanged()
        }
    }

    fun submitFiles(newFiles: List<RecentFile>, onCommitted: (() -> Unit)? = null) {
        filesList = newFiles
        publishMerged(onCommitted)
    }

    fun setNativeAd(ad: NativeAd?) {
        if (nativeAd === ad) return
        nativeAd = ad
        adToken++
        publishMerged()
    }

    fun isAdPosition(position: Int): Boolean =
        position in 0 until itemCount && getItem(position) is Row.Ad

    private fun publishMerged(onCommitted: (() -> Unit)? = null) {
        val rows = ArrayList<Row>(filesList.size + 1)
        filesList.forEach { rows.add(Row.FileItem(it)) }
        val targetPos = adPosition.coerceAtLeast(0)
        if (nativeAd != null && filesList.size >= targetPos) {
            rows.add(targetPos, Row.Ad(adToken))
        }
        submitList(rows, onCommitted)
    }

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is Row.Ad -> TYPE_AD
        is Row.FileItem -> if (isGridMode) TYPE_GRID else TYPE_LIST
    }

    inner class NativeAdViewHolder(val binding: ItemNativeAdSmallBinding) :
        RecyclerView.ViewHolder(binding.root)

    inner class ListViewHolder(val binding: ItemRecentFileBinding) :
        RecyclerView.ViewHolder(binding.root)

    inner class GridViewHolder(val binding: ItemRecentFileGridBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_AD -> NativeAdViewHolder(ItemNativeAdSmallBinding.inflate(inflater, parent, false))
            TYPE_GRID -> GridViewHolder(ItemRecentFileGridBinding.inflate(inflater, parent, false))
            else -> ListViewHolder(ItemRecentFileBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is Row.Ad -> {
                val ad = nativeAd ?: return
                if (holder is NativeAdViewHolder) {
                    AdHelper.populateNativeAdView(ad, holder.binding.nativeAdView)
                }
            }
            is Row.FileItem -> {
                val file = row.file
                val isSelected = file.id in selectedIds
                val inSelectionMode = selectedIds.isNotEmpty()
                when (holder) {
                    is ListViewHolder -> bindList(holder.binding, file, isSelected, inSelectionMode)
                    is GridViewHolder -> bindGrid(holder.binding, file, isSelected, inSelectionMode)
                }
            }
        }
    }

    private fun bindList(
        binding: ItemRecentFileBinding,
        file: RecentFile,
        isSelected: Boolean,
        inSelectionMode: Boolean
    ) = with(binding) {
        val ctx = root.context
        val uri = file.uri.toUri()
        val isPdf = ShareUtils.isPdfFile(ctx, uri, file.name)

        if (isPdf) {
            ivThumb.isVisible = false
            tvPdfBadge.isVisible = true
        } else {
            tvPdfBadge.isVisible = false
            ivThumb.isVisible = true
            ivThumb.load(uri) {
                crossfade(true)
                error(R.drawable.ic_image_placeholder)
            }
        }

        tvFileName.text = file.name
        tvFileInfo.text = buildString {
            append(FileUtils.formatSize(file.processedSize))
            if (file.isSmaller && file.savedPercent > 0) {
                append(" · −${file.savedPercent}%")
            }
        }

        tvOperationType.text = file.operationLabel
        val (accentRes, bgRes) = opColors(file.operationType)
        tvOperationType.setTextColor(ContextCompat.getColor(ctx, accentRes))
        tvOperationType.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, bgRes))

        tvDate.text = FileUtils.getRelativeTime(file.dateProcessed)

        if (file.isSmaller && file.savedBytes > 0L) {
            tvSaved.text = ctx.getString(R.string.saved_percent, file.savedPercent)
            tvSaved.visibility = View.VISIBLE
        } else {
            tvSaved.visibility = View.GONE
        }

        ivSelectedCheck.isVisible = isSelected
        layoutRowActions.isVisible = !inSelectionMode
        val density = ctx.resources.displayMetrics.density
        if (isSelected) {
            cardRoot.strokeWidth = (2f * density).toInt()
            cardRoot.strokeColor = ContextCompat.getColor(ctx, R.color.brand_primary_500)
        } else {
            cardRoot.strokeWidth = (1f * density).toInt()
            cardRoot.strokeColor = resolveAttrColor(ctx, R.attr.colorStroke)
        }

        btnShare.setOnClickListener { onShare(file) }
        btnDelete.setOnClickListener { onDelete(file) }
        root.setOnClickListener { onClick(file) }
        root.setOnLongClickListener {
            onLongClick(file)
            true
        }
    }

    private fun bindGrid(
        binding: ItemRecentFileGridBinding,
        file: RecentFile,
        isSelected: Boolean,
        inSelectionMode: Boolean
    ) = with(binding) {
        val ctx = root.context
        val uri = file.uri.toUri()
        val isPdf = ShareUtils.isPdfFile(ctx, uri, file.name)

        if (isPdf) {
            ivGridThumb.isVisible = false
            tvGridPdfBadge.isVisible = true
        } else {
            tvGridPdfBadge.isVisible = false
            ivGridThumb.isVisible = true
            ivGridThumb.load(uri) {
                crossfade(true)
                error(R.drawable.ic_image_placeholder)
            }
        }

        tvGridName.text = file.name
        tvGridOp.text = file.operationLabel
        tvGridInfo.text = "${FileUtils.formatSize(file.processedSize)} · ${FileUtils.getRelativeTime(file.dateProcessed)}"

        if (file.isSmaller && file.savedBytes > 0L) {
            tvGridSaved.text = ctx.getString(R.string.saved_percent, file.savedPercent)
            tvGridSaved.isVisible = true
        } else {
            tvGridSaved.isVisible = false
        }

        ivGridSelected.isVisible = isSelected
        btnGridShare.isVisible = !inSelectionMode
        val density = ctx.resources.displayMetrics.density
        if (isSelected) {
            cardGridRoot.strokeWidth = (2.2f * density).toInt()
            cardGridRoot.strokeColor = ContextCompat.getColor(ctx, R.color.brand_primary_500)
        } else {
            cardGridRoot.strokeWidth = (1f * density).toInt()
            cardGridRoot.strokeColor = resolveAttrColor(ctx, R.attr.colorStroke)
        }

        btnGridShare.setOnClickListener { onShare(file) }
        root.setOnClickListener { onClick(file) }
        root.setOnLongClickListener {
            onLongClick(file)
            true
        }
    }

    private fun opColors(type: RecentFile.OperationType): Pair<Int, Int> = when (type) {
        RecentFile.OperationType.COMPRESS -> R.color.tool_compress_accent to R.color.tool_compress_bg
        RecentFile.OperationType.CONVERT -> R.color.tool_convert_accent to R.color.tool_convert_bg
        RecentFile.OperationType.RESIZE -> R.color.tool_resize_accent to R.color.tool_resize_bg
        RecentFile.OperationType.CROP -> R.color.tool_crop_accent to R.color.tool_crop_bg
        RecentFile.OperationType.ROTATE -> R.color.tool_rotate_accent to R.color.tool_rotate_bg
        RecentFile.OperationType.ASPECT -> R.color.tool_aspect_accent to R.color.tool_aspect_bg
    }

    private fun resolveAttrColor(ctx: android.content.Context, attrRes: Int): Int {
        val tv = TypedValue()
        ctx.theme.resolveAttribute(attrRes, tv, true)
        return tv.data
    }

    companion object {
        private const val TYPE_LIST = 0
        private const val TYPE_GRID = 1
        private const val TYPE_AD = 2
        const val DEFAULT_AD_POSITION = 2

        val DIFF = object : DiffUtil.ItemCallback<Row>() {
            override fun areItemsTheSame(a: Row, b: Row): Boolean = when {
                a is Row.FileItem && b is Row.FileItem -> a.file.id == b.file.id
                a is Row.Ad && b is Row.Ad -> true
                else -> false
            }

            override fun areContentsTheSame(a: Row, b: Row): Boolean = when {
                a is Row.FileItem && b is Row.FileItem -> a.file == b.file
                a is Row.Ad && b is Row.Ad -> a.token == b.token
                else -> false
            }
        }
    }
}
