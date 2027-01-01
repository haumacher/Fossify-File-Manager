package org.fossify.filemanager.views

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.core.widget.TextViewCompat
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getColoredDrawableWithColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.filemanager.R
import org.fossify.filemanager.databinding.ItemPathSegmentBinding
import org.fossify.filemanager.helpers.PathSegment

/** Shows the folders leading from the root of the current storage location to the current folder. */
class PathBar(context: Context, attrs: AttributeSet) : HorizontalScrollView(context, attrs) {
    private val inflater = LayoutInflater.from(context)
    private val itemsLayout = LinearLayout(context)
    private var segments = emptyList<PathSegment>()

    var onSegmentClicked: ((path: String) -> Unit)? = null

    init {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        itemsLayout.orientation = LinearLayout.HORIZONTAL
        addView(itemsLayout, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    fun update(segments: List<PathSegment>) {
        if (this.segments == segments) {
            return
        }

        this.segments = segments
        refresh()
        post { smoothScrollTo(if (layoutDirection == View.LAYOUT_DIRECTION_RTL) 0 else itemsLayout.width, 0) }
    }

    /** Rebuilds the segments, call it after colors or font sizes have changed. */
    fun refresh() {
        itemsLayout.removeAllViews()
        segments.forEachIndexed { index, segment ->
            addSegment(segment, isFirst = index == 0, isLast = index == segments.lastIndex)
        }
        beVisibleIf(segments.isNotEmpty())
    }

    private fun addSegment(segment: PathSegment, isFirst: Boolean, isLast: Boolean) {
        val color = if (isLast) context.getProperPrimaryColor() else context.getProperTextColor()
        ItemPathSegmentBinding.inflate(inflater, itemsLayout, true).root.apply {
            text = segment.name
            setTextSize(TypedValue.COMPLEX_UNIT_PX, context.getTextSize())
            setTextColor(color)
            if (!isFirst) {
                val separator = resources.getColoredDrawableWithColor(R.drawable.ic_chevron_right_vector, color)
                TextViewCompat.setCompoundDrawablesRelativeWithIntrinsicBounds(this, separator, null, null, null)
            }

            if (!isLast) {
                setOnClickListener { onSegmentClicked?.invoke(segment.path) }
            }
        }
    }
}
