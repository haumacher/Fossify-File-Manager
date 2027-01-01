package org.fossify.filemanager.adapters

import android.annotation.SuppressLint
import android.app.Activity
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.getColoredDrawableWithColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.filemanager.R
import org.fossify.filemanager.databinding.ItemPickFolderBinding
import org.fossify.filemanager.helpers.FileEntry

class PickFolderAdapter(
    private val activity: Activity,
    private val onClick: (FileEntry) -> Unit
) : RecyclerView.Adapter<PickFolderAdapter.ViewHolder>() {
    class ViewHolder(val binding: ItemPickFolderBinding) : RecyclerView.ViewHolder(binding.root)

    private val textColor = activity.getProperTextColor()
    private val iconColor = activity.getProperPrimaryColor()

    var folders = emptyList<FileEntry>()
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getItemCount() = folders.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemPickFolderBinding.inflate(activity.layoutInflater, parent, false)
        val icon = activity.resources.getColoredDrawableWithColor(R.drawable.ic_folder_vector, iconColor)
        binding.pickFolderIcon.setImageDrawable(icon)
        binding.pickFolderName.setTextColor(textColor)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val folder = folders[position]
        holder.binding.pickFolderName.text = folder.name
        holder.binding.root.setOnClickListener { onClick(folder) }
    }
}
