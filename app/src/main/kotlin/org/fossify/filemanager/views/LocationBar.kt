package org.fossify.filemanager.views

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.getDialogBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.helpers.LOWER_ALPHA
import org.fossify.commons.helpers.MEDIUM_ALPHA
import org.fossify.filemanager.R
import org.fossify.filemanager.databinding.ItemLocationAddBinding
import org.fossify.filemanager.databinding.ItemLocationChipBinding
import org.fossify.filemanager.models.StorageLocation

/**
 * A row of chips for switching between storage locations, followed by a button for adding new ones. Only the selected
 * one is left while it is collapsed, to make room for the path of the current folder.
 */
class LocationBar(context: Context, attrs: AttributeSet) : HorizontalScrollView(context, attrs) {
    interface Listener {
        fun locationClicked(location: StorageLocation)

        fun locationLongClicked(location: StorageLocation, view: View): Boolean = false

        fun addLocationClicked() = Unit
    }

    private val inflater = LayoutInflater.from(context)
    private val itemsLayout = LinearLayout(context)
    private var locations = emptyList<StorageLocation>()
    private var selectedPath: String? = null
    private var isCollapsed = false

    var listener: Listener? = null
    var isAddingEnabled = true

    init {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        itemsLayout.orientation = LinearLayout.HORIZONTAL
        addView(itemsLayout, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    fun update(locations: List<StorageLocation>, selectedPath: String?, isCollapsed: Boolean) {
        if (this.locations == locations && this.selectedPath == selectedPath && this.isCollapsed == isCollapsed) {
            return
        }

        val scrollToSelection = this.selectedPath != selectedPath || this.isCollapsed != isCollapsed
        this.locations = locations
        this.selectedPath = selectedPath
        this.isCollapsed = isCollapsed
        refresh()
        if (scrollToSelection) {
            post { scrollToSelection() }
        }
    }

    /** Rebuilds the chips, call it after colors or font sizes have changed. */
    fun refresh() {
        itemsLayout.removeAllViews()
        getVisibleLocations().forEach { addChip(it) }
        if (isAddingEnabled && !isCollapsed) {
            addAddButton()
        }
    }

    private fun getVisibleLocations(): List<StorageLocation> {
        return if (isCollapsed) locations.filter { it.path == selectedPath } else locations
    }

    private fun addChip(location: StorageLocation) {
        val isLocationSelected = location.path == selectedPath
        ItemLocationChipBinding.inflate(inflater, itemsLayout, true).root.apply {
            text = location.name
            isSelected = isLocationSelected
            setTextSize(TypedValue.COMPLEX_UNIT_PX, context.getTextSize())
            setTextColor(if (isLocationSelected) context.getProperPrimaryColor() else context.getProperTextColor())
            setupChipBackground(this, isLocationSelected)
            setOnClickListener { listener?.locationClicked(location) }
            setOnLongClickListener { listener?.locationLongClicked(location, it) == true }
        }
    }

    private fun addAddButton() {
        ItemLocationAddBinding.inflate(inflater, itemsLayout, true).root.apply {
            applyColorFilter(context.getProperPrimaryColor())
            setupChipBackground(this, false)
            setOnClickListener { listener?.addLocationClicked() }
        }
    }

    private fun setupChipBackground(view: View, isSelected: Boolean) {
        val primaryColor = context.getProperPrimaryColor()
        val background = (view.background.mutate() as RippleDrawable).getDrawable(0) as GradientDrawable
        background.setColor(
            if (isSelected) primaryColor.adjustAlpha(LOWER_ALPHA) else context.getDialogBackgroundColor()
        )
        background.setStroke(
            resources.getDimensionPixelSize(R.dimen.one_dp),
            if (isSelected) primaryColor else primaryColor.adjustAlpha(MEDIUM_ALPHA)
        )
    }

    private fun scrollToSelection() {
        val index = getVisibleLocations().indexOfFirst { it.path == selectedPath }
        val chip = itemsLayout.getChildAt(index) ?: return
        smoothScrollTo(chip.left + (chip.width - width) / 2, 0)
    }
}
