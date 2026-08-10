package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.view.View
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper

abstract class BaseFragment : Fragment() {
    protected fun View.applyStatusBarInsets() = InsetsHelper.applyStatusBar(this)

    protected fun View.applyStatusBarMarginInsets() = InsetsHelper.applyStatusBarMargin(this)

    protected fun View.applyNavBarInsets() = InsetsHelper.applyNavigationBar(this)

    protected fun View.applySystemBarInsets() = InsetsHelper.applySystemBars(this)

    protected fun setStatusBarColor(@ColorInt color: Int, lightIcons: Boolean = false) {
        activity?.let {
            InsetsHelper.setStatusBarColor(it, color, lightIcons)
        }
    }

    protected fun setStatusBarColorRes(@ColorRes colorRes: Int, lightIcons: Boolean = false) {
        val color = ContextCompat.getColor(requireContext(), colorRes)
        setStatusBarColor(color, lightIcons)
    }

    protected fun setLightStatusBarIcons(lightBackground: Boolean) {
        activity?.let {
            InsetsHelper.setLightBackgroundIcons(it, lightBackground)
        }
    }
}