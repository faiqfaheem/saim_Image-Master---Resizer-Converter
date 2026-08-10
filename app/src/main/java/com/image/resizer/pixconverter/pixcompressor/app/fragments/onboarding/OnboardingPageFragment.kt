package com.image.resizer.pixconverter.pixcompressor.app.fragments.onboarding

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentOnboardingPageBinding

class OnboardingPageFragment : Fragment() {

    private var _binding: FragmentOnboardingPageBinding? = null
    private val binding get() = _binding!!

    private data class OnboardingPageData(
        val imageRes: Int,
        val titleRes: Int,
        val descRes: Int,
        val pageNumber: String,
        val titleColorRes: Int
    )

    companion object {
        private const val ARG_POSITION = "position"

        fun newInstance(position: Int): OnboardingPageFragment {
            return OnboardingPageFragment().apply {
                arguments = Bundle().apply { putInt(ARG_POSITION, position) }
            }
        }

        private val pages = listOf(
            OnboardingPageData(
                imageRes = R.drawable.ic_onboard1,
                titleRes = R.string.onboard_title_1,
                descRes = R.string.onboard_desc_1,
                pageNumber = "01",
                titleColorRes = R.color.brand_primary_500
            ),
            OnboardingPageData(
                imageRes = R.drawable.ic_onboard2,
                titleRes = R.string.onboard_title_2,
                descRes = R.string.onboard_desc_2,
                pageNumber = "02",
                titleColorRes = R.color.brand_green_500
            ),
            OnboardingPageData(
                imageRes = R.drawable.ic_onboard3,
                titleRes = R.string.onboard_title_3,
                descRes = R.string.onboard_desc_3,
                pageNumber = "03",
                titleColorRes = R.color.brand_primary_600
            ),
            OnboardingPageData(
                imageRes = R.drawable.ic_onboard4,
                titleRes = R.string.onboard_title_4,
                descRes = R.string.onboard_desc_4,
                pageNumber = "04",
                titleColorRes = R.color.brand_primary_500
            )
        )
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentOnboardingPageBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val position = arguments?.getInt(ARG_POSITION, 0) ?: 0
        val pageData = pages.getOrElse(position) { pages[0] }

        binding.apply {
            ivOnboardingImage.setImageResource(pageData.imageRes)
            tvTitle.setText(pageData.titleRes)
            tvTitle.setTextColor(ContextCompat.getColor(requireContext(), pageData.titleColorRes))
            tvDescription.setText(pageData.descRes)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}