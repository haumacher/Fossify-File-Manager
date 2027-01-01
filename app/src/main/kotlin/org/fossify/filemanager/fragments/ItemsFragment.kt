package org.fossify.filemanager.fragments

import android.annotation.SuppressLint
import android.content.Context
import android.os.Parcelable
import android.util.AttributeSet
import android.view.ContextThemeWrapper
import android.view.View
import androidx.appcompat.widget.PopupMenu
import androidx.recyclerview.widget.GridLayoutManager
import java.io.File
import java.io.IOException
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.*
import org.fossify.commons.extensions.getReadablePath
import org.fossify.commons.helpers.*
import org.fossify.commons.helpers.PathSegment
import org.fossify.commons.helpers.SafClient
import org.fossify.commons.helpers.SafDocument
import org.fossify.commons.helpers.callProvider
import org.fossify.commons.helpers.getPathSegments
import org.fossify.commons.helpers.isSafPath
import org.fossify.commons.models.FileDirItem
import org.fossify.commons.models.SafSource
import org.fossify.commons.views.MyGridLayoutManager
import org.fossify.commons.views.MyRecyclerView
import org.fossify.filemanager.R
import org.fossify.filemanager.activities.MainActivity
import org.fossify.filemanager.activities.SimpleActivity
import org.fossify.filemanager.adapters.ItemsAdapter
import org.fossify.filemanager.databinding.ItemsFragmentBinding
import org.fossify.filemanager.dialogs.CreateNewItemDialog
import org.fossify.filemanager.dialogs.EnterNameDialog
import org.fossify.filemanager.extensions.config
import org.fossify.filemanager.extensions.isPathOnRoot
import org.fossify.filemanager.helpers.MAX_COLUMN_COUNT
import org.fossify.filemanager.helpers.RootHelpers
import org.fossify.commons.helpers.StorageLocations
import org.fossify.commons.helpers.StorageVolumesObserver
import org.fossify.filemanager.helpers.UNKNOWN_CHILDREN_COUNT
import org.fossify.commons.helpers.getRootPath
import org.fossify.filemanager.interfaces.ItemOperationsListener
import org.fossify.filemanager.models.ListItem
import org.fossify.commons.models.StorageLocation
import org.fossify.commons.services.CopyService
import org.fossify.commons.views.LocationBar

class ItemsFragment(context: Context, attributeSet: AttributeSet) : MyViewPagerFragment<MyViewPagerFragment.ItemsInnerBinding>(context, attributeSet),
    ItemOperationsListener,
    LocationBar.Listener {
    private var showHidden = false
    private var lastSearchedText = ""
    private var scrollStates = HashMap<String, Parcelable>()
    private var zoomListener: MyRecyclerView.MyZoomListener? = null

    private var storedItems = ArrayList<ListItem>()
    private var itemsIgnoringSearch = ArrayList<ListItem>()
    private var locations = emptyList<StorageLocation>()
    private var readOnlyFolderPath: String? = null
    private val copyListener = CopyService.Listener { request ->
        // the destination can be a new folder, created inside of the current one when it was picked
        val isDestination = "${request.destination.trimEnd('/')}/".startsWith("${currentPath.trimEnd('/')}/")
        val isSource = request.isMove && request.files.any { it.path.getParentPath() == currentPath.trimEnd('/') }
        // do not interrupt the user while selecting files
        if ((isDestination || isSource) && getRecyclerAdapter()?.isSelecting != true) {
            refreshFragment()
        }
    }
    private val volumesObserver = StorageVolumesObserver(context) { refreshLocations() }
    private lateinit var binding: ItemsFragmentBinding

    override fun onFinishInflate() {
        super.onFinishInflate()
        binding = ItemsFragmentBinding.bind(this)
        innerBinding = ItemsInnerBinding(binding)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        volumesObserver.start()
        CopyService.addListener(copyListener)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        volumesObserver.stop()
        CopyService.removeListener(copyListener)
    }

    override fun setupFragment(activity: SimpleActivity) {
        if (this.activity == null) {
            this.activity = activity
            binding.apply {
                locationBar.listener = this@ItemsFragment
                pathBar.onSegmentClicked = { openPath(it) }
                itemsSwipeRefresh.setOnRefreshListener { refreshFragment() }
                itemsFab.setOnClickListener {
                    if (isCreateDocumentIntent) {
                        (activity as MainActivity).createDocumentConfirmed(currentPath)
                    } else {
                        createNewItem()
                    }
                }
            }
        }
    }

    override fun onResume(textColor: Int) {
        context!!.updateTextColors(this)
        getRecyclerAdapter()?.apply {
            updatePrimaryColor()
            updateTextColor(textColor)
            initDrawables()
        }

        binding.apply {
            val properPrimaryColor = context!!.getProperPrimaryColor()
            itemsFastscroller.updateColors(properPrimaryColor)
            progressBar.setIndicatorColor(properPrimaryColor)
            progressBar.trackColor = properPrimaryColor.adjustAlpha(LOWER_ALPHA)

            locationBar.refresh()
            pathBar.refresh()

            itemsSwipeRefresh.isEnabled = lastSearchedText.isEmpty() && activity?.config?.enablePullToRefresh != false
        }

        refreshLocations()
    }

    override fun setupFontSize() {
        getRecyclerAdapter()?.updateFontSizes()
        binding.locationBar.refresh()
        binding.pathBar.refresh()
    }

    override fun setupDateTimeFormat() {
        getRecyclerAdapter()?.updateDateTimeFormat()
    }

    override fun finishActMode() {
        getRecyclerAdapter()?.finishActMode()
    }

    fun openPath(path: String, forceRefresh: Boolean = false) {
        if ((activity as? BaseSimpleActivity)?.isAskingPermissions == true) {
            return
        }

        var realPath = path.trimEnd('/')
        if (realPath.isEmpty()) {
            realPath = "/"
        }

        scrollStates[currentPath] = getScrollState()!!
        currentPath = realPath
        showHidden = context!!.config.shouldShowHidden()
        showProgressBar()
        activity?.runOnUiThread {
            // loading can take a while, so show right away where we are heading to
            updateLocationViews()
            (activity as? MainActivity)?.refreshMenuItems()
        }
        getItems(currentPath) { originalPath, listItems ->
            if (currentPath != originalPath) {
                return@getItems
            }

            FileDirItem.sorting = context!!.config.getFolderSorting(currentPath)
            listItems.sort()

            if (context!!.config.getFolderViewType(currentPath) == VIEW_TYPE_GRID && listItems.none { it.isSectionTitle }) {
                if (listItems.any { it.mIsDirectory } && listItems.any { !it.mIsDirectory }) {
                    val firstFileIndex = listItems.indexOfFirst { !it.mIsDirectory }
                    if (firstFileIndex != -1) {
                        val sectionTitle = ListItem("", "", false, 0, 0, 0, false, true)
                        listItems.add(firstFileIndex, sectionTitle)
                    }
                }
            }

            itemsIgnoringSearch = listItems
            activity?.runOnUiThread {
                (activity as? MainActivity)?.refreshMenuItems()
                addItems(listItems, forceRefresh)
                if (context != null && currentViewType != context!!.config.getFolderViewType(currentPath)) {
                    setupLayoutManager()
                }
                hideProgressBar()
            }
        }
    }

    private fun addItems(items: ArrayList<ListItem>, forceRefresh: Boolean = false) {
        activity?.runOnUiThread {
            binding.itemsSwipeRefresh.isRefreshing = false
            updateLocationViews()
            if (!forceRefresh && items.hashCode() == storedItems.hashCode()) {
                return@runOnUiThread
            }

            storedItems = items
            ItemsAdapter(activity as SimpleActivity, storedItems, this, binding.itemsList, isPickMultipleIntent, binding.itemsSwipeRefresh) {
                if ((it as? ListItem)?.isSectionTitle == true) {
                    openDirectory(it.mPath)
                    searchClosed()
                } else {
                    itemClicked(it as FileDirItem)
                }
            }.apply {
                setupZoomListener(zoomListener)
                binding.itemsList.adapter = this
            }

            if (context.areSystemAnimationsEnabled) {
                binding.itemsList.scheduleLayoutAnimation()
            }

            getRecyclerLayoutManager().onRestoreInstanceState(scrollStates[currentPath])
        }
    }

    private fun getScrollState() = getRecyclerLayoutManager().onSaveInstanceState()

    private fun getRecyclerLayoutManager() = (binding.itemsList.layoutManager as MyGridLayoutManager)

    @SuppressLint("NewApi")
    private fun getItems(path: String, callback: (originalPath: String, items: ArrayList<ListItem>) -> Unit) {
        ensureBackgroundThread {
            if (activity?.isDestroyed == false && activity?.isFinishing == false) {
                val config = context!!.config
                if (path.isSafPath()) {
                    getSafItems(path, callback)
                    checkCreatingSupported(path)
                } else if (context.isRestrictedSAFOnlyRoot(path)) {
                    activity?.runOnUiThread { hideProgressBar() }
                    activity?.handleAndroidSAFDialog(path, openInSystemAppAllowed = true) {
                        if (!it) {
                            activity?.toast(R.string.no_storage_permissions)
                            return@handleAndroidSAFDialog
                        }
                        val getProperChildCount = context!!.config.getFolderViewType(currentPath) == VIEW_TYPE_LIST
                        context.getAndroidSAFFileItems(path, context.config.shouldShowHidden(), getProperChildCount) { fileItems ->
                            callback(path, getListItemsFromFileDirItems(fileItems))
                        }
                    }
                } else if (context!!.isPathOnOTG(path) && config.OTGTreeUri.isNotEmpty()) {
                    val getProperFileSize = context!!.config.getFolderSorting(currentPath) and SORT_BY_SIZE != 0
                    context!!.getOTGItems(path, config.shouldShowHidden(), getProperFileSize) {
                        callback(path, getListItemsFromFileDirItems(it))
                    }
                } else if (!config.enableRootAccess || !context!!.isPathOnRoot(path)) {
                    getRegularItemsOf(path, callback)
                } else {
                    RootHelpers(activity!!).getFiles(path, callback)
                }
            }
        }
    }

    /** Not every folder of a documents provider accepts new files, e.g. a list of recently used ones. */
    private fun checkCreatingSupported(path: String) {
        val isSupported = try {
            callProvider { SafClient(context).getDocument(path).canCreateChildren }
        } catch (_: IOException) {
            true
        } catch (_: SecurityException) {
            true
        }

        activity?.runOnUiThread {
            if (currentPath == path) {
                readOnlyFolderPath = if (isSupported) null else path
                updateLocationViews()
            }
        }
    }

    private fun getSafItems(path: String, callback: (originalPath: String, items: ArrayList<ListItem>) -> Unit) {
        fun isActive() = currentPath == path && activity?.isDestroyed == false && activity?.isFinishing == false

        var hasResult = false
        try {
            SafClient(context).listChildren(path, ::isActive) { documents, isLoading ->
                // do not show an empty folder while there is nothing to show yet
                if (documents.isNotEmpty() || !isLoading) {
                    hasResult = true
                    callback(path, getListItemsFromSafDocuments(documents))
                }

                if (isLoading && isActive()) {
                    activity?.runOnUiThread { showProgressBar() }
                }
            }
        } catch (_: SecurityException) {
            if (isActive()) {
                activity?.toast(R.string.storage_location_access_lost)
                callback(path, ArrayList())
                refreshLocations()
            }
        } catch (e: IOException) {
            if (isActive()) {
                activity?.showErrorToast(e)
                if (hasResult) {
                    activity?.runOnUiThread { hideProgressBar() }
                } else {
                    callback(path, ArrayList())
                }
            }
        }
    }

    private fun getListItemsFromSafDocuments(documents: List<SafDocument>): ArrayList<ListItem> {
        return documents
            .filter { showHidden || !it.name.startsWith(".") }
            .filter { document ->
                wantedMimeTypes.any {
                    isProperMimeType(it, document.path, document.isDirectory, document.mimeType)
                }
            }
            .mapTo(ArrayList()) {
                // counting the children would require an additional request per folder
                val children = if (it.isDirectory) UNKNOWN_CHILDREN_COUNT else 0
                ListItem(it.path, it.name, it.isDirectory, children, it.size, it.modified, false, false, document = it)
            }
    }

    private fun getRegularItemsOf(path: String, callback: (originalPath: String, items: ArrayList<ListItem>) -> Unit) {
        val items = ArrayList<ListItem>()
        val files = File(path).listFiles()?.filterNotNull()
        if (context == null || files == null) {
            callback(path, items)
            return
        }

        val isSortingBySize = context!!.config.getFolderSorting(currentPath) and SORT_BY_SIZE != 0
        val getProperChildCount = context!!.config.getFolderViewType(currentPath) == VIEW_TYPE_LIST
        val lastModifieds = context!!.getFolderLastModifieds(path)

        for (file in files) {
            val listItem = getListItemFromFile(file, isSortingBySize, lastModifieds, false)
            if (listItem != null) {
                if (wantedMimeTypes.any { isProperMimeType(it, file.absolutePath, file.isDirectory) }) {
                    items.add(listItem)
                }
            }
        }

        // send out the initial item list asap, get proper child count asynchronously as it can be slow
        callback(path, items)

        if (getProperChildCount) {
            items.filter { it.mIsDirectory }.forEach {
                if (context != null) {
                    val childrenCount = it.getDirectChildrenCount(activity as BaseSimpleActivity, showHidden)
                    if (childrenCount != 0) {
                        activity?.runOnUiThread {
                            getRecyclerAdapter()?.updateChildCount(it.mPath, childrenCount)
                        }
                    }
                }
            }
        }
    }

    private fun getListItemFromFile(file: File, isSortingBySize: Boolean, lastModifieds: HashMap<String, Long>, getProperChildCount: Boolean): ListItem? {
        val curPath = file.absolutePath
        val curName = file.name
        if (!showHidden && curName.startsWith(".")) {
            return null
        }

        var lastModified = lastModifieds.remove(curPath)
        val isDirectory = file.isDirectory
        val children = if (isDirectory && getProperChildCount) file.getDirectChildrenCount(context, showHidden) else 0
        val size = if (isDirectory) {
            if (isSortingBySize) {
                file.getProperSize(showHidden)
            } else {
                0L
            }
        } else {
            file.length()
        }

        if (lastModified == null) {
            lastModified = file.lastModified()
        }

        return ListItem(curPath, curName, isDirectory, children, size, lastModified, false, false)
    }

    private fun getListItemsFromFileDirItems(fileDirItems: ArrayList<FileDirItem>): ArrayList<ListItem> {
        val listItems = ArrayList<ListItem>()
        fileDirItems.forEach {
            val listItem = ListItem(it.path, it.name, it.isDirectory, it.children, it.size, it.modified, false, false)
            if (wantedMimeTypes.any { mimeType -> isProperMimeType(mimeType, it.path, it.isDirectory) }) {
                listItems.add(listItem)
            }
        }
        return listItems
    }

    private fun itemClicked(item: FileDirItem) {
        if (item.isDirectory) {
            openDirectory(item.path)
        } else {
            clickedPath(item.path)
        }
    }

    private fun openDirectory(path: String) {
        (activity as? MainActivity)?.apply {
            openedDirectory()
        }
        openPath(path)
    }

    override fun searchQueryChanged(text: String) {
        lastSearchedText = text
        if (context == null) {
            return
        }

        binding.apply {
            itemsSwipeRefresh.isEnabled = text.isEmpty() && activity?.config?.enablePullToRefresh != false
            when {
                text.isEmpty() -> {
                    itemsFastscroller.beVisible()
                    getRecyclerAdapter()?.updateItems(itemsIgnoringSearch)
                    itemsPlaceholder.beGone()
                    itemsPlaceholder2.beGone()
                    hideProgressBar()
                }

                text.length == 1 -> {
                    itemsFastscroller.beGone()
                    itemsPlaceholder.beVisible()
                    itemsPlaceholder2.beVisible()
                    hideProgressBar()
                }

                else -> {
                    showProgressBar()
                    ensureBackgroundThread {
                        val files = searchFiles(text, currentPath)
                        files.sortBy { it.getParentPath() }

                        if (lastSearchedText != text) {
                            return@ensureBackgroundThread
                        }

                        val listItems = ArrayList<ListItem>()

                        var previousParent = ""
                        files.forEach {
                            val parent = it.mPath.getParentPath()
                            if (!it.isDirectory && parent != previousParent && context != null) {
                                val sectionTitle = getSectionTitle(parent, false)
                                listItems.add(sectionTitle)
                                previousParent = parent
                            }

                            if (it.isDirectory) {
                                val sectionTitle = getSectionTitle(it.path, true)
                                listItems.add(sectionTitle)
                                previousParent = parent
                            }

                            if (!it.isDirectory) {
                                listItems.add(it)
                            }
                        }

                        activity?.runOnUiThread {
                            getRecyclerAdapter()?.updateItems(listItems, text)
                            itemsFastscroller.beVisibleIf(listItems.isNotEmpty())
                            itemsPlaceholder.beVisibleIf(listItems.isEmpty())
                            itemsPlaceholder2.beGone()
                            hideProgressBar()
                        }
                    }
                }
            }
        }
    }

    private fun getSectionTitle(path: String, isDirectory: Boolean): ListItem {
        return ListItem(path, context.getReadablePath(path), isDirectory, 0, 0, 0, true, false)
    }

    private fun searchFiles(text: String, path: String): ArrayList<ListItem> {
        val files = ArrayList<ListItem>()
        if (context == null) {
            return files
        }

        val normalizedText = text.normalizeString()
        if (path.isSafPath()) {
            // searching recursively would fetch every single folder from the server
            return itemsIgnoringSearch.filterTo(files) {
                !it.isGridTypeDivider && it.mName.normalizeString().contains(normalizedText, true)
            }
        }

        val sorting = context!!.config.getFolderSorting(path)
        FileDirItem.sorting = context!!.config.getFolderSorting(currentPath)
        val isSortingBySize = sorting and SORT_BY_SIZE != 0
        File(path).listFiles()?.sortedBy { it.isDirectory }?.forEach {
            if (!showHidden && it.isHidden) {
                return@forEach
            }

            if (it.isDirectory) {
                if (it.name.normalizeString().contains(normalizedText, true)) {
                    val fileDirItem = getListItemFromFile(it, isSortingBySize, HashMap(), false)
                    if (fileDirItem != null) {
                        files.add(fileDirItem)
                    }
                }

                files.addAll(searchFiles(text, it.absolutePath))
            } else {
                if (it.name.normalizeString().contains(normalizedText, true)) {
                    val fileDirItem = getListItemFromFile(it, isSortingBySize, HashMap(), false)
                    if (fileDirItem != null) {
                        files.add(fileDirItem)
                    }
                }
            }
        }
        return files
    }

    private fun searchClosed() {
        binding.apply {
            lastSearchedText = ""
            itemsSwipeRefresh.isEnabled = activity?.config?.enablePullToRefresh != false
            itemsFastscroller.beVisible()
            itemsPlaceholder.beGone()
            itemsPlaceholder2.beGone()
            hideProgressBar()
        }
    }

    private fun createNewItem() {
        CreateNewItemDialog(activity as SimpleActivity, currentPath) {
            if (it) {
                refreshFragment()
            } else {
                activity?.toast(R.string.unknown_error_occurred)
            }
        }
    }

    private fun getRecyclerAdapter() = binding.itemsList.adapter as? ItemsAdapter

    private fun setupLayoutManager() {
        if (context!!.config.getFolderViewType(currentPath) == VIEW_TYPE_GRID) {
            currentViewType = VIEW_TYPE_GRID
            setupGridLayoutManager()
        } else {
            currentViewType = VIEW_TYPE_LIST
            setupListLayoutManager()
        }

        binding.itemsList.adapter = null
        initZoomListener()
        addItems(storedItems, true)
    }

    private fun setupGridLayoutManager() {
        val layoutManager = binding.itemsList.layoutManager as MyGridLayoutManager
        layoutManager.spanCount = context?.config?.fileColumnCnt ?: 3

        layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int {
                return if (getRecyclerAdapter()?.isASectionTitle(position) == true || getRecyclerAdapter()?.isGridTypeDivider(position) == true) {
                    layoutManager.spanCount
                } else {
                    1
                }
            }
        }
    }

    private fun setupListLayoutManager() {
        val layoutManager = binding.itemsList.layoutManager as MyGridLayoutManager
        layoutManager.spanCount = 1
        zoomListener = null
    }

    private fun initZoomListener() {
        if (context?.config?.getFolderViewType(currentPath) == VIEW_TYPE_GRID) {
            val layoutManager = binding.itemsList.layoutManager as MyGridLayoutManager
            zoomListener = object : MyRecyclerView.MyZoomListener {
                override fun zoomIn() {
                    if (layoutManager.spanCount > 1) {
                        reduceColumnCount()
                        getRecyclerAdapter()?.finishActMode()
                    }
                }

                override fun zoomOut() {
                    if (layoutManager.spanCount < MAX_COLUMN_COUNT) {
                        increaseColumnCount()
                        getRecyclerAdapter()?.finishActMode()
                    }
                }
            }
        } else {
            zoomListener = null
        }
    }

    private fun increaseColumnCount() {
        if (currentViewType == VIEW_TYPE_GRID) {
            context!!.config.fileColumnCnt += 1
            (activity as? MainActivity)?.updateFragmentColumnCounts()
        }
    }

    private fun reduceColumnCount() {
        if (currentViewType == VIEW_TYPE_GRID) {
            context!!.config.fileColumnCnt -= 1
            (activity as? MainActivity)?.updateFragmentColumnCounts()
        }
    }

    override fun columnCountChanged() {
        (binding.itemsList.layoutManager as MyGridLayoutManager).spanCount = context!!.config.fileColumnCnt
        (activity as? MainActivity)?.refreshMenuItems()
        getRecyclerAdapter()?.apply {
            notifyItemRangeChanged(0, listItems.size)
        }
    }

    fun showProgressBar() {
        binding.progressBar.show()
    }

    private fun hideProgressBar() {
        binding.progressBar.hide()
    }

    /** The folder containing the current one, or null at the root of a storage location. */
    fun getParentFolder(): String? {
        val segments = getCurrentPathSegments()
        return when (segments.size) {
            0 -> null
            1 -> getRootPath(currentPath)
            else -> segments[segments.lastIndex - 1].path
        }
    }

    fun refreshLocations() {
        ensureBackgroundThread {
            val newLocations = StorageLocations(context).load(context.config.enableRootAccess)
            post {
                val currentRoot = getRootPath(currentPath)
                val wasCurrentRemoved = locations.any { it.path == currentRoot }
                        && newLocations.none { it.path == currentRoot }
                locations = newLocations
                if (wasCurrentRemoved) {
                    openPath(context.config.homeFolder)
                }
                updateLocationViews()
            }
        }
    }

    private fun updateLocationViews() {
        val segments = getCurrentPathSegments()
        binding.locationBar.update(locations, getRootPath(currentPath), isCollapsed = segments.isNotEmpty())
        binding.pathBar.update(segments)
        // the result of a create document request is a file URI, which documents providers do not have
        val isCreatingImpossible = isCreateDocumentIntent || currentPath == readOnlyFolderPath
        binding.itemsFab.beGoneIf(currentPath.isSafPath() && isCreatingImpossible)
    }

    private fun getCurrentPathSegments(): List<PathSegment> {
        return if (currentPath.isEmpty()) emptyList() else getPathSegments(currentPath, getRootPath(currentPath))
    }

    private fun getRootPath(path: String): String {
        return locations.getRootPath(context, path)
    }

    override fun toggleFilenameVisibility() {
        getRecyclerAdapter()?.updateDisplayFilenamesInGrid()
    }

    override fun locationClicked(location: StorageLocation) {
        getRecyclerAdapter()?.finishActMode()
        if (location.accessRequestUri != null) {
            (activity as? MainActivity)?.pickStorageLocation(location.accessRequestUri)
        } else {
            (activity as? MainActivity)?.openedDirectory()
            openPath(location.path)
        }
    }

    override fun locationLongClicked(location: StorageLocation, view: View): Boolean {
        val source = location.safSource ?: return false
        // the default theme can lead to white text on a white background
        PopupMenu(ContextThemeWrapper(context, context.getPopupMenuTheme()), view).apply {
            menu.add(R.string.rename).setOnMenuItemClickListener {
                renameSource(source)
                true
            }
            menu.add(R.string.remove).setOnMenuItemClickListener {
                askRemoveSource(source)
                true
            }
            show()
        }
        return true
    }

    override fun addLocationClicked() {
        getRecyclerAdapter()?.finishActMode()
        (activity as? MainActivity)?.pickStorageLocation()
    }

    private fun renameSource(source: SafSource) {
        EnterNameDialog(activity as SimpleActivity, R.string.rename, source.name) {
            StorageLocations(context).renameSource(source, it)
            refreshLocations()
        }
    }

    private fun askRemoveSource(source: SafSource) {
        val question = context.getString(R.string.storage_location_removal_confirmation, source.name)
        ConfirmationDialog(activity as SimpleActivity, question) {
            StorageLocations(context).removeSource(source)
            refreshLocations()
        }
    }

    override fun refreshFragment() {
        openPath(currentPath)
    }

    override fun deleteFiles(files: ArrayList<FileDirItem>) {
        val hasFolder = files.any { it.isDirectory }
        handleFileDeleting(files, hasFolder)
    }

    override fun selectedPaths(paths: ArrayList<String>) {
        (activity as MainActivity).pickedPaths(paths)
    }
}
