package com.example.peak.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.tv.material3.*
import com.example.peak.ui.components.HomeBaseLayout
import com.example.peak.ui.components.sidebar.SidebarItemType
import com.example.peak.ui.screens.home.HomeConstants
import kotlinx.coroutines.launch

// PEAK Authentic Dark Navy & Slate Design Tokens
private val PeakDeepNavy = Color(0xFF040B16)
private val PeakLeftPaneTint = Color(0xFF060E1C)
private val PeakCardUnfocusedBg = Color(0xFF0A1424)
private val PeakCardSelectedBg = Color(0xFF101D30)
private val PeakCardFocusedBg = Color(0xFF15253C)
private val PeakModalBg = Color(0xFF0A1322)
private val PeakInputBg = Color(0xFF121F33)
private val PeakPillBg = Color(0xFF132236)
private val PeakToggleOnTrack = Color(0xFF243D5C)
private val PeakToggleOffTrack = Color(0xFF111C2D)

@Immutable
private sealed interface SettingsPaneEntry {
    val key: String

    @Immutable
    data class SectionHeader(
        val title: String,
        override val key: String = "header_$title"
    ) : SettingsPaneEntry

    @Immutable
    data class OptionItem(
        val item: SettingsItem,
        val isFirstOption: Boolean,
        val isLastOption: Boolean,
        override val key: String = item.id
    ) : SettingsPaneEntry
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onSidebarItemSelected: (SidebarItemType) -> Unit = {},
    onNavigateToAddons: () -> Unit = {},
    onBackClick: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val categories = remember { SettingsCategoryId.entries }
    var selectedCategoryName by rememberSaveable {
        mutableStateOf(SettingsCategoryId.PLAYBACK_VIDEO.name)
    }
    val selectedCategory = remember(selectedCategoryName) {
        SettingsCategoryId.entries.firstOrNull { it.name == selectedCategoryName }
            ?: SettingsCategoryId.PLAYBACK_VIDEO
    }

    var isRightPaneFocused by remember { mutableStateOf(false) }
    var resumeToAddonsItem by rememberSaveable { mutableStateOf(false) }

    val navFocusRequester = remember { FocusRequester() }
    val categoryRequesters = remember {
        SettingsCategoryId.entries.associateWith { FocusRequester() }
    }
    val itemRequesters = remember { HashMap<String, FocusRequester>() }
    val lastFocusedItemByCategory = remember { HashMap<SettingsCategoryId, String>() }

    fun requesterForItem(itemId: String): FocusRequester {
        return itemRequesters.getOrPut(itemId) { FocusRequester() }
    }

    val categoryOptions = remember(uiState.items, selectedCategory) {
        uiState.items.filter { it.category == selectedCategory }
    }

    val paneEntries = remember(categoryOptions) {
        buildList {
            var lastSection = ""
            categoryOptions.forEachIndexed { optionIdx, item ->
                if (item.sectionTitle.isNotBlank() && item.sectionTitle != lastSection) {
                    lastSection = item.sectionTitle
                    add(SettingsPaneEntry.SectionHeader(title = item.sectionTitle))
                }
                add(
                    SettingsPaneEntry.OptionItem(
                        item = item,
                        isFirstOption = optionIdx == 0,
                        isLastOption = optionIdx == categoryOptions.lastIndex
                    )
                )
            }
        }
    }

    val rightPaneListStates = remember { HashMap<SettingsCategoryId, LazyListState>() }
    val activeListState = remember(selectedCategory) {
        rightPaneListStates.getOrPut(selectedCategory) { LazyListState() }
    }

    val activeCategoryRequester = categoryRequesters.getValue(selectedCategory)
    val preferredRightItemId = lastFocusedItemByCategory[selectedCategory]
        ?.takeIf { rememberedId -> categoryOptions.any { it.id == rememberedId } }
        ?: categoryOptions.firstOrNull()?.id

    fun focusCategoryInRail(category: SettingsCategoryId) {
        if (selectedCategoryName != category.name) {
            selectedCategoryName = category.name
        }
        isRightPaneFocused = false
        val requester = categoryRequesters.getValue(category)
        coroutineScope.launch {
            repeat(3) {
                val focused = try {
                    requester.requestFocus()
                    true
                } catch (_: Exception) {
                    false
                }
                if (focused) return@launch
                withFrameNanos { }
            }
        }
    }

    fun focusRightPaneForCategory(category: SettingsCategoryId) {
        if (selectedCategoryName != category.name) {
            selectedCategoryName = category.name
        }
        val itemsForCategory = uiState.items.filter { it.category == category }
        val targetId = lastFocusedItemByCategory[category]
            ?.takeIf { id -> itemsForCategory.any { it.id == id } }
            ?: itemsForCategory.firstOrNull()?.id
            ?: return

        val requester = requesterForItem(targetId)
        val listState = rightPaneListStates.getOrPut(category) { LazyListState() }

        coroutineScope.launch {
            for (attempt in 0 until 4) {
                val focused = try {
                    requester.requestFocus()
                    true
                } catch (_: Exception) {
                    false
                }
                if (focused) break
                if (attempt == 0) {
                    listState.scrollToItem(0)
                }
                withFrameNanos { }
            }
        }
    }

    val isDialogOpen = uiState.showPhoneSetupDialog || uiState.showRdApiKeyDialog

    BackHandler(enabled = true) {
        when {
            uiState.showRdApiKeyDialog -> viewModel.closeRdApiKeyDialog()
            uiState.showPhoneSetupDialog -> viewModel.stopPhoneSetup()
            isRightPaneFocused -> focusCategoryInRail(selectedCategory)
            else -> onBackClick()
        }
    }

    // Initial focus & deterministic restoration after returning from AddonManagementScreen
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTrigger by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTrigger++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(resumeTrigger) {
        if (resumeTrigger <= 0 || isDialogOpen) return@LaunchedEffect
        val targetRequester = if (resumeToAddonsItem) {
            resumeToAddonsItem = false
            selectedCategoryName = SettingsCategoryId.SOURCES_ADDONS.name
            requesterForItem("addons")
        } else {
            categoryRequesters.getValue(selectedCategory)
        }
        repeat(4) {
            withFrameNanos { }
            val focused = try {
                targetRequester.requestFocus()
                true
            } catch (_: Exception) {
                false
            }
            if (focused) return@LaunchedEffect
        }
    }

    HomeBaseLayout(
        selectedSidebarItem = SidebarItemType.SETTINGS,
        onSidebarItemSelected = onSidebarItemSelected,
        focusedMovieProvider = { null },
        navFocusRequester = navFocusRequester,
        contentFocusRequester = activeCategoryRequester,
        heroHud = null
    ) { modifier ->
        Box(
            modifier = modifier
                .fillMaxSize()
                .focusProperties { canFocus = !isDialogOpen }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = HomeConstants.HOME_SIDEBAR_WIDTH)
            ) {
                // LEFT PANE (~32% width): Breadcrumb + SETTINGS Title + Category Rail + D-Pad Footer
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(0.32f)
                        .background(PeakLeftPaneTint.copy(alpha = 0.62f))
                        .padding(start = 24.dp, end = 24.dp, top = 36.dp, bottom = 24.dp)
                        .focusGroup(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Tracked Breadcrumb
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "SETTINGS › ",
                                color = Color.White.copy(alpha = 0.44f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 1.0.sp,
                                maxLines = 1
                            )
                            Text(
                                text = selectedCategory.railTitle,
                                color = Color.White.copy(alpha = 0.86f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = "SETTINGS",
                            color = Color.White,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        )

                        Spacer(modifier = Modifier.height(28.dp))

                        // Category Rail
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            categories.forEachIndexed { index, category ->
                                val badgeText = if (
                                    category == SettingsCategoryId.SOURCES_ADDONS &&
                                    uiState.activeAddonCount > 0
                                ) {
                                    "${uiState.activeAddonCount} Active"
                                } else {
                                    null
                                }
                                val rightRequester = preferredRightItemId?.let { requesterForItem(it) }

                                SettingsCategoryRailCard(
                                    category = category,
                                    isSelected = selectedCategory == category,
                                    badgeText = badgeText,
                                    focusRequester = categoryRequesters.getValue(category),
                                    onFocused = {
                                        isRightPaneFocused = false
                                        if (selectedCategoryName != category.name) {
                                            selectedCategoryName = category.name
                                        }
                                    },
                                    onOpenOptions = {
                                        focusRightPaneForCategory(category)
                                    },
                                    onMoveToSidebar = {
                                        try {
                                            navFocusRequester.requestFocus()
                                        } catch (_: Exception) {
                                        }
                                    },
                                    modifier = Modifier.focusProperties {
                                        left = navFocusRequester
                                        if (rightRequester != null && selectedCategory == category) {
                                            right = rightRequester
                                        }
                                        if (index == 0) up = FocusRequester.Cancel
                                        if (index == categories.lastIndex) down = FocusRequester.Cancel
                                    }
                                )
                            }
                        }
                    }

                    // Bottom D-Pad Remote Legend
                    Text(
                        text = "▲/▼ Navigate  ·  ◄/► Pane  ·  OK Select  ·  BACK Exit",
                        color = Color.White.copy(alpha = 0.42f),
                        fontSize = 11.sp,
                        letterSpacing = 0.4.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Vertical Hairline Divider
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(1.dp)
                        .background(Color.White.copy(alpha = 0.08f))
                )

                // RIGHT PANE (~69% width): Active Category Title, Subtitle & Grouped Setting Cards
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 40.dp, end = 48.dp, top = 36.dp)
                ) {
                    Text(
                        text = selectedCategory.headerTitle,
                        color = Color.White,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.3.sp
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = selectedCategory.description,
                        color = Color.White.copy(alpha = 0.56f),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    LazyColumn(
                        state = activeListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .focusGroup(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 48.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(
                            items = paneEntries,
                            key = { it.key },
                            contentType = { entry ->
                                when (entry) {
                                    is SettingsPaneEntry.SectionHeader -> "section_header"
                                    is SettingsPaneEntry.OptionItem -> "setting_option"
                                }
                            }
                        ) { entry ->
                            when (entry) {
                                is SettingsPaneEntry.SectionHeader -> {
                                    Text(
                                        text = entry.title,
                                        color = Color.White.copy(alpha = 0.48f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 1.6.sp,
                                        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
                                    )
                                }

                                is SettingsPaneEntry.OptionItem -> {
                                    val item = entry.item
                                    val itemRequester = requesterForItem(item.id)
                                    SettingsRow(
                                        item = item,
                                        onToggle = { viewModel.onToggleItem(item.id) },
                                        onAction = {
                                            if (item.id == "addons") {
                                                resumeToAddonsItem = true
                                                onNavigateToAddons()
                                            } else {
                                                viewModel.onActionItem(item.id, context)
                                            }
                                        },
                                        onFocused = {
                                            if (!isRightPaneFocused) {
                                                isRightPaneFocused = true
                                            }
                                            lastFocusedItemByCategory[selectedCategory] = item.id
                                        },
                                        onReturnToCategoryRail = {
                                            focusCategoryInRail(selectedCategory)
                                        },
                                        modifier = Modifier
                                            .focusRequester(itemRequester)
                                            .focusProperties {
                                                left = activeCategoryRequester
                                                right = FocusRequester.Cancel
                                                if (entry.isFirstOption) up = FocusRequester.Cancel
                                                if (entry.isLastOption) down = FocusRequester.Cancel
                                            }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (uiState.showPhoneSetupDialog) {
                PhoneSetupDialog(
                    bitmap = uiState.phoneSetupQrBitmap,
                    url = uiState.phoneSetupUrl,
                    pendingChanges = uiState.pendingConfigChanges,
                    onConfirm = { viewModel.confirmConfigChanges() },
                    onReject = { viewModel.rejectConfigChanges() },
                    onDismiss = { viewModel.stopPhoneSetup() }
                )
            }

            if (uiState.showRdApiKeyDialog) {
                RdApiKeyDialog(
                    inputValue = uiState.rdApiKeyInput,
                    onValueChange = { viewModel.onRdApiKeyInputChanged(it) },
                    onSave = { viewModel.saveRdApiKey() },
                    onClear = { viewModel.clearRdApiKey() },
                    onDismiss = { viewModel.closeRdApiKeyDialog() }
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SettingsCategoryRailCard(
    category: SettingsCategoryId,
    isSelected: Boolean,
    badgeText: String?,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onOpenOptions: () -> Unit,
    onMoveToSidebar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val shape = remember { RoundedCornerShape(12.dp) }

    val restingContainer = if (isSelected) {
        PeakCardSelectedBg.copy(alpha = 0.92f)
    } else {
        PeakCardUnfocusedBg.copy(alpha = 0.72f)
    }
    val restingBorderColor = if (isSelected) {
        Color.White.copy(alpha = 0.28f)
    } else {
        Color.White.copy(alpha = 0.07f)
    }
    val contentAlpha = if (isFocused || isSelected) 1f else 0.65f

    Surface(
        onClick = onOpenOptions,
        interactionSource = interactionSource,
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = restingContainer,
            focusedContainerColor = PeakCardFocusedBg,
            pressedContainerColor = PeakCardFocusedBg
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, restingBorderColor),
                shape = shape
            ),
            focusedBorder = Border(
                border = BorderStroke(1.75.dp, Color.White),
                shape = shape
            )
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { state ->
                if (state.isFocused) {
                    onFocused()
                }
            }
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (keyEvent.key) {
                        Key.DirectionLeft -> {
                            onMoveToSidebar()
                            true
                        }
                        Key.DirectionRight -> {
                            onOpenOptions()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .background(
                            color = Color.White.copy(alpha = if (isFocused || isSelected) 0.14f else 0.07f),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = category.icon(),
                        contentDescription = null,
                        tint = Color.White.copy(alpha = contentAlpha),
                        modifier = Modifier.size(15.dp)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Text(
                    text = category.railTitle,
                    color = Color.White.copy(alpha = contentAlpha),
                    fontSize = 13.sp,
                    fontWeight = if (isFocused || isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    letterSpacing = 0.6.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (badgeText != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .background(Color.White.copy(alpha = 0.08f), CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = badgeText,
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SettingsRow(
    item: SettingsItem,
    onToggle: () -> Unit,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onReturnToCategoryRail: () -> Unit = {}
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val shape = remember { RoundedCornerShape(12.dp) }

    Surface(
        onClick = {
            when (item.type) {
                SettingsItemType.TOGGLE -> onToggle()
                SettingsItemType.ACTION,
                SettingsItemType.VALUE_CYCLE -> onAction()
                SettingsItemType.INFO -> Unit
            }
        },
        interactionSource = interactionSource,
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = PeakCardUnfocusedBg.copy(alpha = 0.80f),
            focusedContainerColor = PeakCardFocusedBg.copy(alpha = 0.96f),
            pressedContainerColor = PeakCardFocusedBg
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                shape = shape
            ),
            focusedBorder = Border(
                border = BorderStroke(1.75.dp, Color.White),
                shape = shape
            )
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(74.dp)
            .onFocusChanged { state ->
                if (state.isFocused) {
                    onFocused()
                }
            }
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.DirectionLeft) {
                    onReturnToCategoryRail()
                    true
                } else {
                    false
                }
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 16.dp)
            ) {
                Text(
                    text = item.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                item.subtitle?.let { subtitle ->
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = if (isFocused) 0.72f else 0.54f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            when (item.type) {
                SettingsItemType.TOGGLE -> {
                    SettingsToggle(checked = item.isEnabled)
                }

                SettingsItemType.ACTION,
                SettingsItemType.VALUE_CYCLE,
                SettingsItemType.INFO -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!item.valueBadge.isNullOrBlank()) {
                            SettingsValueBadge(
                                text = item.valueBadge,
                                isFocused = isFocused
                            )
                        }
                        if (item.showChevron) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = if (isFocused) 0.90f else 0.48f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsValueBadge(
    text: String,
    isFocused: Boolean
) {
    val badgeShape = remember { RoundedCornerShape(8.dp) }
    Box(
        modifier = Modifier
            .background(
                color = if (isFocused) Color.White.copy(alpha = 0.12f) else PeakPillBg,
                shape = badgeShape
            )
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = if (isFocused) 0.28f else 0.12f),
                shape = badgeShape
            )
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = if (isFocused) 0.96f else 0.84f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SettingsToggle(checked: Boolean) {
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 30.dp else 0.dp,
        animationSpec = tween(durationMillis = 160),
        label = "thumbOffset"
    )
    val trackColor = if (checked) PeakToggleOnTrack else PeakToggleOffTrack
    val borderColor = if (checked) Color.White.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.12f)

    Box(
        modifier = Modifier
            .width(58.dp)
            .height(28.dp)
            .background(trackColor, CircleShape)
            .border(1.dp, borderColor, CircleShape)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = if (checked) "ON" else "OFF",
            color = Color.White.copy(alpha = if (checked) 0.92f else 0.48f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
            modifier = Modifier
                .align(if (checked) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(
                    start = if (checked) 6.dp else 0.dp,
                    end = if (checked) 0.dp else 5.dp
                )
        )

        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(20.dp)
                .background(
                    color = if (checked) Color.White else Color.White.copy(alpha = 0.55f),
                    shape = CircleShape
                )
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PhoneSetupDialog(
    bitmap: android.graphics.Bitmap?,
    url: String?,
    pendingChanges: String?,
    onConfirm: () -> Unit,
    onReject: () -> Unit,
    onDismiss: () -> Unit
) {
    val primaryFocusRequester = remember { FocusRequester() }
    LaunchedEffect(pendingChanges) {
        withFrameNanos { }
        try {
            primaryFocusRequester.requestFocus()
        } catch (_: Exception) {
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PeakDeepNavy.copy(alpha = 0.88f)),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .width(460.dp)
                .wrapContentHeight()
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp)),
            shape = RoundedCornerShape(16.dp),
            colors = SurfaceDefaults.colors(containerColor = PeakModalBg)
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Remote Phone Setup",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Scan with your phone on the same Wi-Fi network",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.58f)
                )

                Spacer(modifier = Modifier.height(18.dp))

                if (pendingChanges != null) {
                    Text(
                        text = "Configuration Update Received",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = pendingChanges,
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Row {
                        Button(
                            onClick = onReject,
                            colors = peakSecondaryDialogButtonColors()
                        ) {
                            Text("Reject", fontSize = 13.sp)
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Button(
                            onClick = onConfirm,
                            colors = peakPrimaryDialogButtonColors(),
                            modifier = Modifier.focusRequester(primaryFocusRequester)
                        ) {
                            Text("Apply", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "QR Code",
                            modifier = Modifier
                                .size(230.dp)
                                .background(Color.White, RoundedCornerShape(10.dp))
                                .padding(10.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = url ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.62f)
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    Button(
                        onClick = onDismiss,
                        colors = peakSecondaryDialogButtonColors(),
                        modifier = Modifier.focusRequester(primaryFocusRequester)
                    ) {
                        Text("Close", fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun RdApiKeyDialog(
    inputValue: String,
    onValueChange: (String) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val inputFocusRequester = remember { FocusRequester() }
    var isInputFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        try {
            inputFocusRequester.requestFocus()
        } catch (_: Exception) {
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PeakDeepNavy.copy(alpha = 0.88f)),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .width(460.dp)
                .wrapContentHeight()
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp)),
            shape = RoundedCornerShape(16.dp),
            colors = SurfaceDefaults.colors(containerColor = PeakModalBg)
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = "Real-Debrid API Key",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Enter your private API token from real-debrid.com/apitoken.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.68f)
                )

                Spacer(modifier = Modifier.height(18.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .background(PeakInputBg, RoundedCornerShape(10.dp))
                        .border(
                            width = if (isInputFocused) 1.75.dp else 1.dp,
                            color = if (isInputFocused) Color.White else Color.White.copy(alpha = 0.20f),
                            shape = RoundedCornerShape(10.dp)
                        )
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (inputValue.isEmpty()) {
                        Text(
                            text = "Paste API key...",
                            color = Color.White.copy(alpha = 0.38f),
                            fontSize = 15.sp
                        )
                    }
                    BasicTextField(
                        value = inputValue,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                        cursorBrush = SolidColor(Color.White),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onSave() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(inputFocusRequester)
                            .onFocusChanged { isInputFocused = it.isFocused }
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(
                        onClick = onClear,
                        colors = peakSecondaryDialogButtonColors()
                    ) {
                        Text("Clear", fontSize = 13.sp)
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Button(
                        onClick = onDismiss,
                        colors = peakSecondaryDialogButtonColors()
                    ) {
                        Text("Cancel", fontSize = 13.sp)
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Button(
                        onClick = onSave,
                        colors = peakPrimaryDialogButtonColors()
                    ) {
                        Text("Save", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun peakSecondaryDialogButtonColors(): ButtonColors = ButtonDefaults.colors(
    containerColor = Color.White.copy(alpha = 0.10f),
    focusedContainerColor = Color.White,
    contentColor = Color.White,
    focusedContentColor = PeakDeepNavy
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun peakPrimaryDialogButtonColors(): ButtonColors = ButtonDefaults.colors(
    containerColor = Color.White.copy(alpha = 0.22f),
    focusedContainerColor = Color.White,
    contentColor = Color.White,
    focusedContentColor = PeakDeepNavy
)

private fun SettingsCategoryId.icon(): ImageVector = when (this) {
    SettingsCategoryId.PLAYBACK_VIDEO -> Icons.Default.PlayArrow
    SettingsCategoryId.SCREEN_CUSTOMISATION -> ScreenCustomisationIcon
    SettingsCategoryId.SOURCES_ADDONS -> AddonPuzzleIcon
    SettingsCategoryId.ABOUT_DIAGNOSTICS -> Icons.Default.Settings
}

private val ScreenCustomisationIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ScreenCustomisation",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.White)) {
            // Top-left hero block
            moveTo(3.0f, 13.0f)
            horizontalLineTo(11.0f)
            verticalLineTo(3.0f)
            horizontalLineTo(3.0f)
            verticalLineTo(13.0f)
            close()
            // Bottom-left row block
            moveTo(3.0f, 21.0f)
            horizontalLineTo(11.0f)
            verticalLineTo(15.0f)
            horizontalLineTo(3.0f)
            verticalLineTo(21.0f)
            close()
            // Bottom-right card block
            moveTo(13.0f, 21.0f)
            horizontalLineTo(21.0f)
            verticalLineTo(11.0f)
            horizontalLineTo(13.0f)
            verticalLineTo(21.0f)
            close()
            // Top-right banner block
            moveTo(13.0f, 3.0f)
            verticalLineTo(9.0f)
            horizontalLineTo(21.0f)
            verticalLineTo(3.0f)
            horizontalLineTo(13.0f)
            close()
        }
    }.build()
}

private val AddonPuzzleIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "AddonPuzzle",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(20.5f, 11.0f)
            horizontalLineTo(19.0f)
            verticalLineTo(7.0f)
            curveTo(19.0f, 5.9f, 18.1f, 5.0f, 17.0f, 5.0f)
            horizontalLineTo(13.0f)
            verticalLineTo(3.5f)
            curveTo(13.0f, 2.12f, 11.88f, 1.0f, 10.5f, 1.0f)
            reflectiveCurveTo(8.0f, 2.12f, 8.0f, 3.5f)
            verticalLineTo(5.0f)
            horizontalLineTo(4.0f)
            curveTo(2.9f, 5.0f, 2.01f, 5.9f, 2.01f, 7.0f)
            verticalLineTo(10.8f)
            horizontalLineTo(3.5f)
            curveTo(4.99f, 10.8f, 6.2f, 12.01f, 6.2f, 13.5f)
            reflectiveCurveTo(4.99f, 16.2f, 3.5f, 16.2f)
            horizontalLineTo(2.0f)
            verticalLineTo(20.0f)
            curveTo(2.0f, 21.1f, 2.9f, 22.0f, 4.0f, 22.0f)
            horizontalLineTo(7.8f)
            verticalLineTo(20.5f)
            curveTo(7.8f, 19.01f, 9.01f, 17.8f, 10.5f, 17.8f)
            reflectiveCurveTo(13.2f, 19.01f, 13.2f, 20.5f)
            verticalLineTo(22.0f)
            horizontalLineTo(17.0f)
            curveTo(18.1f, 22.0f, 19.0f, 21.1f, 19.0f, 20.0f)
            verticalLineTo(16.0f)
            horizontalLineTo(20.5f)
            curveTo(21.88f, 16.0f, 23.0f, 14.88f, 23.0f, 13.5f)
            reflectiveCurveTo(21.88f, 11.0f, 20.5f, 11.0f)
            close()
        }
    }.build()
}
