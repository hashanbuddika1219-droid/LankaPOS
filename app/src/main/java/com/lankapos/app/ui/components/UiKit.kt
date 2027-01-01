package com.lankapos.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.Bitmap
import com.lankapos.app.R
import com.lankapos.app.core.BarcodeUtils
import com.lankapos.app.core.MediaStoreHelper
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.SaleEntity
import com.lankapos.app.data.local.SaleItemEntity
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads a product/logo thumbnail off the main UI thread backed by MediaStoreHelper's LruCache.
 * Returns immediately on cache hit (zero flicker) and decodes downsampled RGB_565 on Dispatchers.IO otherwise.
 */
@Composable
fun rememberCachedBitmap(path: String, maxPx: Int = 180): Bitmap? {
    val cached = remember(path, maxPx) {
        if (path.isBlank()) null else MediaStoreHelper.getCachedBitmap(path, maxPx)
    }
    val loaded by produceState(initialValue = cached, key1 = path, key2 = maxPx) {
        if (path.isBlank()) {
            value = null
        } else if (value == null) {
            value = withContext(Dispatchers.IO) { MediaStoreHelper.loadBitmap(path, maxPx) }
        }
    }
    return loaded
}

data class PosDropdownOption(
    val value: String,
    val label: String = value,
    val subtitle: String = ""
)

/**
 * Clean, reliable dropdown selector with a clear ▼ arrow icon.
 * Opens a crisp white picker dialog with optional search & custom entry so it works smoothly
 * inside nested LazyColumns, bottom sheets, and full-screen forms without clipping.
 */
@Composable
fun PosDropdownField(
    label: String,
    selectedLabel: String,
    options: List<PosDropdownOption>,
    onSelect: (PosDropdownOption) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    allowCustom: Boolean = false,
    customHint: String = "Type new value",
    customValues: Set<String> = emptySet(),
    onAddCustomOption: ((String) -> Unit)? = null,
    onDeleteCustomOption: ((String) -> Unit)? = null,
    onOpenAddCustomDialog: (() -> Unit)? = null,
    isError: Boolean = false
) {
    val s = com.lankapos.app.i18n.LocalAppStrings.current
    val resolvedPlaceholder = placeholder.ifBlank { s.selectOption }
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = if (label.isNotBlank()) ({ Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }) else null,
            placeholder = { Text(resolvedPlaceholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = {
                Icon(Icons.Default.ArrowDropDown, contentDescription = "Select $label", tint = InkMuted)
            },
            isError = isError,
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(12.dp))
                .clickable { expanded = true }
        )
    }

    if (expanded) {
        var query by remember { mutableStateOf("") }
        val filtered = remember(options, query) {
            val q = query.trim()
            if (q.isEmpty()) options
            else options.filter { it.label.contains(q, true) || it.subtitle.contains(q, true) || it.value.contains(q, true) }
        }
        AlertDialog(
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(label.ifBlank { resolvedPlaceholder }, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (onOpenAddCustomDialog != null) {
                        TextButton(
                            onClick = {
                                expanded = false
                                onOpenAddCustomDialog()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("+ ${s.add}", color = BrandBlue, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (options.size > 5 || allowCustom || onAddCustomOption != null) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text(if (allowCustom || onAddCustomOption != null) "${s.search} / $customHint" else "${s.search}...") },
                            leadingIcon = { Icon(Icons.Default.Search, null, tint = InkSubtle, modifier = Modifier.size(18.dp)) },
                            trailingIcon = if (query.isNotEmpty()) {
                                { IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, s.clear, modifier = Modifier.size(16.dp)) } }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    val trimmedQ = query.trim()
                    if ((allowCustom || onAddCustomOption != null) && trimmedQ.isNotBlank() && options.none { it.label.equals(trimmedQ, true) || it.value.equals(trimmedQ, true) }) {
                        Surface(
                            onClick = {
                                onAddCustomOption?.invoke(trimmedQ)
                                onSelect(PosDropdownOption(trimmedQ, trimmedQ))
                                expanded = false
                            },
                            color = BrandBlueSoft,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BrandBlueTint),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "+ ${s.save} \"$trimmedQ\"",
                                color = BrandBlueDark,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                    if (filtered.isEmpty()) {
                        Text(s.noMatchingOptions, color = InkSubtle, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(filtered, key = { "${it.value}_${it.label}" }) { opt ->
                                val isSelected = opt.label == selectedLabel || opt.value == selectedLabel
                                val isCustomItem = opt.value in customValues || opt.label in customValues
                                Surface(
                                    onClick = {
                                        onSelect(opt)
                                        expanded = false
                                    },
                                    color = if (isSelected) BrandBlueSoft else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                opt.label,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSelected) BrandBlueDark else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (opt.subtitle.isNotBlank()) {
                                                Text(opt.subtitle, style = MaterialTheme.typography.labelSmall, color = InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (isCustomItem && onDeleteCustomOption != null) {
                                                IconButton(
                                                    onClick = { onDeleteCustomOption(opt.value) },
                                                    modifier = Modifier.size(30.dp)
                                                ) {
                                                    Icon(Icons.Default.Close, s.delete, tint = InkSubtle, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                            if (isSelected) {
                                                Icon(Icons.Default.Check, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { expanded = false }) { Text(s.close) } }
        )
    }
}

@Composable
fun PosCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val border = BorderStroke(
        width = if (borderColor != null) 1.5.dp else 1.dp,
        color = borderColor ?: MaterialTheme.colorScheme.outline.copy(alpha = 0.78f)
    )
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = MaterialTheme.colorScheme.surface,
            border = border,
            shadowElevation = 0.5.dp,
            modifier = modifier
        ) { Column(content = content) }
    } else {
        Surface(
            shape = shape,
            color = MaterialTheme.colorScheme.surface,
            border = border,
            shadowElevation = 0.5.dp,
            modifier = modifier
        ) { Column(content = content) }
    }
}

/** Balanced chip: neutral light-gray/outlined when unselected, BrandBlue accent strictly when selected. */
@Composable
fun PosChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) BrandBlue else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, if (selected) BrandBlue else MaterialTheme.colorScheme.outline),
        modifier = modifier.heightIn(min = 34.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
        ) {
            Text(
                text = label,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun StatusBadge(text: String, fg: Color, bg: Color, modifier: Modifier = Modifier) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val useDarkPill = isDark && bg.luminance() > 0.65f
    val resolvedBg = if (useDarkPill) fg.copy(alpha = 0.16f) else bg
    val resolvedFg = if (useDarkPill && fg.luminance() < 0.25f) {
        Color(
            red = (fg.red + 0.45f).coerceAtMost(1f),
            green = (fg.green + 0.45f).coerceAtMost(1f),
            blue = (fg.blue + 0.45f).coerceAtMost(1f),
            alpha = 1f
        )
    } else {
        fg
    }
    val border = if (useDarkPill) BorderStroke(1.dp, resolvedFg.copy(alpha = 0.30f)) else null
    Surface(color = resolvedBg, border = border, shape = RoundedCornerShape(999.dp), modifier = modifier) {
        Text(
            text = text,
            color = resolvedFg,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

/** Neutral light-gray badge for metadata tags (Emp No, counts, secondary info). */
@Composable
fun NeutralBadge(text: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = modifier
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp)
        )
    }
}

/**
 * Executive 2-row top header shared across Retail POS, Company Attendance, and Tuition dashboards:
 * - Row 1: Crisp framed Logo + full uncrowded Shop Name (and optional subtitle) on the left;
 *   symmetric circular Lock button + circular Account Avatar (or Sign In pill) on the right.
 * - Row 2: Clean horizontally scrollable chip strip (Business Category, Cloud Sync status,
 *   Owner-only Admin badge, Sales-Rep badge) so nothing ever clips or collides.
 */
@Composable
fun DashboardTopHeader(
    shopName: String,
    logoPath: String,
    businessEmoji: String,
    businessName: String,
    onOpenBusinessProfiles: () -> Unit,
    syncLabel: String,
    syncDotColor: Color,
    onSyncClick: (() -> Unit)? = null,
    isSuperAdmin: Boolean,
    onOpenAdminPanel: () -> Unit,
    activeRepCode: String,
    onOpenRepPortal: () -> Unit,
    userInitial: String?,
    signInLabel: String,
    onAvatarClick: () -> Unit,
    onOpenSignIn: () -> Unit,
    onOpenLock: () -> Unit,
    subtitle: String = "",
    adminLabel: String = "Admin",
    activationLabel: String = "",
    activationWarning: Boolean = false,
    avatarMenuContent: @Composable BoxScope.() -> Unit = {}
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Row 1: Brand Identity + Symmetric Action Icons
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.White,
                border = BorderStroke(
                    1.dp,
                    if (isDark) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                ),
                shadowElevation = if (isDark) 0.dp else 1.dp,
                modifier = Modifier.size(44.dp)
            ) {
                val logoBmp = rememberCachedBitmap(logoPath, maxPx = 140)
                if (logoBmp != null) {
                    Image(
                        bitmap = logoBmp.asImageBitmap(),
                        contentDescription = shopName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Image(
                        painter = painterResource(R.drawable.zelvo_logo),
                        contentDescription = "BILLQIVA",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = shopName,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.3).sp
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (userInitial != null) {
                    Box {
                        Surface(
                            onClick = onAvatarClick,
                            shape = CircleShape,
                            color = BrandBlue,
                            border = BorderStroke(
                                1.5.dp,
                                if (isDark) Color(0xFF93C5FD).copy(alpha = 0.55f) else BrandBlueTint
                            ),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = userInitial,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                        avatarMenuContent()
                    }
                } else {
                    Surface(
                        onClick = onOpenSignIn,
                        shape = RoundedCornerShape(999.dp),
                        color = BrandBlue
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Login, null, tint = Color.White, modifier = Modifier.size(15.dp))
                            Text(
                                text = signInLabel,
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1
                            )
                        }
                    }
                }

                Surface(
                    onClick = onOpenLock,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.72f else 0.85f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Lock",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }

        // Row 2: Clean Horizontally Scrollable Status & Role Strip (zero truncation or clipping)
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Business Category Switcher Chip
            item {
                val chipBg = if (isDark) Color(0xFF172554).copy(alpha = 0.55f) else BrandBlueSoft
                val chipBorder = if (isDark) Color(0xFF3B82F6).copy(alpha = 0.38f) else BrandBlueTint
                val chipFg = if (isDark) Color(0xFFBFDBFE) else BrandBlueDark
                Surface(
                    onClick = onOpenBusinessProfiles,
                    shape = RoundedCornerShape(999.dp),
                    color = chipBg,
                    border = BorderStroke(1.dp, chipBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "$businessEmoji $businessName",
                            color = chipFg,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            softWrap = false
                        )
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = chipFg.copy(alpha = 0.8f),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            // Cloud Sync Status Chip
            if (syncLabel.isNotBlank()) {
                item {
                    val syncBg = if (isDark) syncDotColor.copy(alpha = 0.14f) else syncDotColor.copy(alpha = 0.11f)
                    val syncBorder = syncDotColor.copy(alpha = if (isDark) 0.35f else 0.28f)
                    val syncFg = if (isDark && syncDotColor.luminance() < 0.35f) {
                        Color(
                            red = (syncDotColor.red + 0.32f).coerceAtMost(1f),
                            green = (syncDotColor.green + 0.32f).coerceAtMost(1f),
                            blue = (syncDotColor.blue + 0.32f).coerceAtMost(1f),
                            alpha = 1f
                        )
                    } else {
                        syncDotColor
                    }
                    Surface(
                        onClick = { onSyncClick?.invoke() },
                        enabled = onSyncClick != null,
                        shape = RoundedCornerShape(999.dp),
                        color = syncBg,
                        border = BorderStroke(1.dp, syncBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(syncFg, CircleShape)
                            )
                            Text(
                                text = syncLabel,
                                color = syncFg,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // 30-Day Activation Countdown Chip (Day X/30 • Yd left)
            if (activationLabel.isNotBlank()) {
                item {
                    val accent = if (activationWarning) AmberWarn else BrandBlue
                    val chipBg = if (isDark) accent.copy(alpha = 0.16f) else if (activationWarning) AmberBg else BrandBlueSoft
                    val chipBorder = accent.copy(alpha = if (isDark) 0.42f else 0.32f)
                    val chipFg = if (isDark) {
                        if (activationWarning) Color(0xFFFDE68A) else Color(0xFFBFDBFE)
                    } else {
                        if (activationWarning) Color(0xFF92400E) else BrandBlueDark
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = chipBg,
                        border = BorderStroke(1.dp, chipBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(if (activationWarning) AmberWarn else EmeraldPay, CircleShape)
                            )
                            Text(
                                text = activationLabel,
                                color = chipFg,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // Owner Super-Admin Quick Access Chip
            if (isSuperAdmin) {
                item {
                    Surface(
                        onClick = onOpenAdminPanel,
                        shape = RoundedCornerShape(999.dp),
                        color = if (isDark) Color(0xFF064E3B).copy(alpha = 0.45f) else Color(0xFF0F172A),
                        border = BorderStroke(1.dp, Color(0xFF4ADE80).copy(alpha = 0.42f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.AdminPanelSettings,
                                contentDescription = adminLabel,
                                tint = Color(0xFF4ADE80),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = adminLabel,
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // Sales Rep Quick Access Chip
            if (activeRepCode.isNotBlank()) {
                item {
                    Surface(
                        onClick = onOpenRepPortal,
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xFF065F46),
                        border = BorderStroke(1.dp, Color(0xFF34D399).copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.Badge,
                                contentDescription = "Sales Rep",
                                tint = Color(0xFFA7F3D0),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "#$activeRepCode",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Non-blocking heads-up notification banner shown at the top on app entry after Day 28
 * of a 30-day activation cycle. Slides down smoothly, auto-dismisses after 5.5 seconds
 * (or on tap), and NEVER blocks user interaction with the screen beneath it.
 */
@Composable
fun ActivationReminderNotificationBanner(
    visible: Boolean,
    title: String,
    badgeLabel: String,
    body: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = androidx.compose.animation.slideInVertically(initialOffsetY = { -it - 40 }) +
            androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.slideOutVertically(targetOffsetY = { -it - 40 }) +
            androidx.compose.animation.fadeOut(),
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Surface(
            onClick = onDismiss,
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0F172A).copy(alpha = 0.96f),
            border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.65f)),
            shadowElevation = 8.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(AmberWarn.copy(alpha = 0.2f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.AdminPanelSettings,
                        contentDescription = null,
                        tint = Color(0xFFFBBF24),
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = title,
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = AmberWarn.copy(alpha = 0.24f)
                        ) {
                            Text(
                                text = badgeLabel,
                                color = Color(0xFFFDE68A),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp)
                            )
                        }
                    }
                    Text(
                        text = body,
                        color = Color(0xFFE2E8F0),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = Color(0xFF94A3B8), modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
fun TopBarHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                } else {
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 19.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically, content = actions)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
        }
    }
}

@Composable
fun EmptyBox(icon: ImageVector, title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier.size(60.dp).background(BrandBlueSoft, RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(28.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = InkSubtle, textAlign = TextAlign.Center)
    }
}

/** Realistic thermal receipt live preview card reflecting every shop customization setting. */
@Composable
fun ReceiptPreviewCard(
    shop: ShopEntity,
    sale: SaleEntity,
    items: List<SaleItemEntity>,
    modifier: Modifier = Modifier
) {
    val logoBmp = rememberCachedBitmap(if (shop.showLogo) shop.logoPath else "", maxPx = 240)
    val baseSp = when (shop.receiptFontSize) {
        "COMPACT" -> 10f
        "LARGE" -> 13f
        else -> 11.5f
    }
    val fontSizeSp = baseSp.sp
    val logoHeightDp = when (shop.logoSize) {
        "SMALL" -> 36.dp
        "LARGE" -> 76.dp
        else -> 54.dp
    }
    val headerAlign = if (shop.headerAlign == "LEFT") TextAlign.Start else TextAlign.Center
    val headerHoriz = if (shop.headerAlign == "LEFT") Alignment.Start else Alignment.CenterHorizontally
    val cur = shop.currency
    val effectivePaperMm = remember(shop.paperWidthMm, shop.printerName, shop.printerAddress, shop.printerType) {
        com.lankapos.app.hardware.ThermalPrinter.resolveEffectiveReceiptWidthMm(shop)
    }

    val effectiveItems = remember(items, sale.id, sale.notes, sale.subtotalCents) {
        if (items.isNotEmpty()) items
        else com.lankapos.app.core.SaleItemsCodec.parseItemsFromNote(
            saleId = sale.id,
            shopId = sale.shopId,
            notes = sale.notes,
            expectedSubtotalCents = sale.subtotalCents
        )
    }
    val totalQty = remember(effectiveItems) { effectiveItems.sumOf { it.qty } }
    val paymentLabel = when (sale.paymentMethod.uppercase()) {
        "BANK" -> "LankaQR"
        "CASH" -> "Cash"
        "CARD" -> "Card"
        "CREDIT" -> "Credit"
        "SPLIT" -> "Split"
        else -> sale.paymentMethod
    }
    val isPaid = sale.creditAmountCents <= 0L
    val totalDisc = sale.itemDiscountCents + sale.billDiscountCents
    val footerText = when {
        shop.receiptFooter.isBlank() || shop.receiptFooter.trim() == "Thank you! Come again." ->
            "Thank you! Come again."
        else -> shop.receiptFooter
    }

    val shopTitle = shop.name.ifBlank { "My Shop" }
    val titleBonusSp = when {
        shopTitle.length > 26 -> 2.5f
        shopTitle.length > 18 -> 3.5f
        else -> 4.5f
    }
    val hasHeaderDetails = shop.headerNote.isNotBlank() ||
        (shop.showAddress && shop.address.isNotBlank()) ||
        (shop.showPhone && shop.phone.isNotBlank()) ||
        (shop.showBrn && shop.brn.isNotBlank()) ||
        (shop.showTin && shop.tin.isNotBlank())
    val topPadDp = when {
        logoBmp != null -> 18.dp
        !hasHeaderDetails -> 22.dp
        else -> 20.dp
    }

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
        shadowElevation = 4.dp,
        modifier = modifier
            .widthIn(max = if (effectivePaperMm >= 80) 360.dp else 320.dp)
            .fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Subtle crisp brand top accent strip
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(BrandBlue)
            )
            Column(
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = topPadDp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = headerHoriz) {
                    if (logoBmp != null) {
                        Image(
                            bitmap = logoBmp.asImageBitmap(),
                            contentDescription = "Shop Logo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .heightIn(max = logoHeightDp)
                                .fillMaxWidth(0.68f)
                                .clip(RoundedCornerShape(4.dp))
                                .padding(bottom = 6.dp)
                        )
                    }
                    Text(
                        text = shopTitle,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = (baseSp + titleBonusSp).sp,
                        color = Color(0xFF0F172A),
                        textAlign = headerAlign
                    )
                    if (shop.headerNote.isNotBlank()) {
                        Text(shop.headerNote, fontSize = (baseSp - 0.5f).sp, color = Color(0xFF334155), textAlign = headerAlign)
                    }
                    if (shop.showAddress && shop.address.isNotBlank()) {
                        Text(shop.address, fontSize = (baseSp - 0.5f).sp, color = Color(0xFF475569), textAlign = headerAlign)
                    }
                    if (shop.showPhone && shop.phone.isNotBlank()) {
                        Text("Tel: ${shop.phone}", fontSize = (baseSp - 0.5f).sp, color = Color(0xFF475569), textAlign = headerAlign)
                    }
                    val regParts = buildList {
                        if (shop.showBrn && shop.brn.isNotBlank()) add("BRN: ${shop.brn}")
                        if (shop.showTin && shop.tin.isNotBlank()) add("TIN: ${shop.tin}")
                    }
                    if (regParts.isNotEmpty()) {
                        Text(regParts.joinToString("  •  "), fontSize = (baseSp - 1.5f).sp, color = Color(0xFF64748B), textAlign = headerAlign)
                    }
                }

                HorizontalDivider(color = Color(0xFFE2E8F0), modifier = Modifier.padding(vertical = 6.dp))

                // Two-column metadata header + crisp PAID / CREDIT badge
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("BILL", fontSize = (baseSp - 2.5f).sp, color = Color(0xFF64748B), fontWeight = FontWeight.Bold)
                        Text("#${sale.invoiceNumber}", fontSize = (baseSp - 0.5f).sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F172A))
                    }
                    Surface(
                        color = if (isPaid) Color(0xFFECFDF5) else Color(0xFFFEF2F2),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, if (isPaid) Color(0xFFA7F3D0) else Color(0xFFFECACA))
                    ) {
                        Text(
                            text = if (isPaid) "✓ PAID" else "CREDIT DUE",
                            color = if (isPaid) Color(0xFF047857) else Color(0xFFDC2626),
                            fontSize = (baseSp - 2f).sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    if (shop.showDateTime) {
                        Column(Modifier.weight(1f)) {
                            Text("DATE & TIME", fontSize = (baseSp - 2.5f).sp, color = Color(0xFF64748B), fontWeight = FontWeight.Bold)
                            Text(Money.formatDateTime(sale.createdAt, shop.timeZone), fontSize = (baseSp - 0.5f).sp, fontFamily = FontFamily.Monospace, color = Color(0xFF0F172A))
                        }
                    } else if (shop.showCashier && sale.cashierName.isNotBlank()) {
                        Column(Modifier.weight(1f)) {
                            Text("CASHIER", fontSize = (baseSp - 2.5f).sp, color = Color(0xFF64748B), fontWeight = FontWeight.Bold)
                            Text(sale.cashierName, fontSize = (baseSp - 0.5f).sp, fontWeight = FontWeight.Medium, color = Color(0xFF0F172A))
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("PAYMENT", fontSize = (baseSp - 2.5f).sp, color = Color(0xFF64748B), fontWeight = FontWeight.Bold)
                        Text(
                            if (shop.showCashier && sale.cashierName.isNotBlank() && shop.showDateTime) "$paymentLabel • ${sale.cashierName}" else paymentLabel,
                            fontSize = (baseSp - 0.5f).sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF0F172A)
                        )
                    }
                }
                if (shop.showCustomer && sale.customerName.isNotBlank()) {
                    Text("Customer: ${sale.customerName}", fontSize = (baseSp - 0.5f).sp, fontWeight = FontWeight.Medium, color = Color(0xFF334155))
                }

                HorizontalDivider(color = Color(0xFF0F172A), thickness = 1.2.dp, modifier = Modifier.padding(vertical = 4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("LN", fontSize = (baseSp - 1.8f).sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF334155), modifier = Modifier.width(24.dp))
                    Text("ITEM", fontSize = (baseSp - 1.8f).sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF334155), modifier = Modifier.weight(1.25f))
                    Text("QTY", fontSize = (baseSp - 1.8f).sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF334155), textAlign = TextAlign.End, modifier = Modifier.width(34.dp))
                    Text("PRICE", fontSize = (baseSp - 1.8f).sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF334155), textAlign = TextAlign.End, modifier = Modifier.width(56.dp))
                    Text("AMOUNT", fontSize = (baseSp - 1.8f).sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF334155), textAlign = TextAlign.End, modifier = Modifier.width(64.dp))
                }
                HorizontalDivider(color = Color(0xFF0F172A), thickness = 1.dp, modifier = Modifier.padding(bottom = 3.dp))

                effectiveItems.forEachIndexed { idx, line ->
                    val hasPrice = line.totalCents > 0L || line.unitPriceCents > 0L
                    val subTag = when {
                        line.barcode.isNotBlank() && line.barcode.length <= 14 -> line.barcode
                        line.unit.isNotBlank() && !line.unit.equals("pcs", ignoreCase = true) -> line.unit
                        else -> ""
                    }
                    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                            Text("${idx + 1})", fontSize = (baseSp - 0.5f).sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A), modifier = Modifier.width(24.dp))
                            Text(line.name, fontSize = (baseSp + 0.2f).sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F172A), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.width(24.dp))
                            Text(subTag, fontSize = (baseSp - 1.5f).sp, fontFamily = FontFamily.Monospace, color = Color(0xFF64748B), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.25f))
                            Text(Money.formatQty(line.qty), fontSize = (baseSp - 1f).sp, fontFamily = FontFamily.Monospace, color = Color(0xFF0F172A), textAlign = TextAlign.End, modifier = Modifier.width(34.dp))
                            Text(if (hasPrice) Money.formatPlain(line.unitPriceCents) else "", fontSize = (baseSp - 1f).sp, fontFamily = FontFamily.Monospace, color = Color(0xFF334155), textAlign = TextAlign.End, modifier = Modifier.width(56.dp))
                            Text(
                                if (hasPrice) Money.formatPlain(line.totalCents) else line.unit.ifBlank { "pcs" },
                                fontSize = (baseSp - 0.5f).sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0F172A),
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(64.dp)
                            )
                        }
                        if (shop.showDiscounts && line.discountCents > 0L) {
                            Text("    Disc: -${Money.formatPlain(line.discountCents)}", fontSize = (baseSp - 1.8f).sp, color = Color(0xFF047857))
                        }
                    }
                }

                HorizontalDivider(color = Color(0xFF0F172A), thickness = 1.2.dp, modifier = Modifier.padding(vertical = 4.dp))
                if ((shop.showDiscounts && totalDisc > 0L) || sale.taxCents > 0L) {
                    ReceiptRow("Subtotal", Money.formatPlain(sale.subtotalCents), fontSizeSp)
                }
                if (shop.showDiscounts && totalDisc > 0L) {
                    ReceiptRow("Discount", "-${Money.formatPlain(totalDisc)}", fontSizeSp)
                }
                if (sale.taxCents > 0L) {
                    ReceiptRow("Tax (${shop.taxRate}%)", Money.formatPlain(sale.taxCents), fontSizeSp)
                }

                // Crisp highlighted TOTAL box so the final amount is unmistakable
                Surface(
                    color = Color(0xFFF8FAFC),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("TOTAL", fontSize = (baseSp + 3.5f).sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0F172A))
                        Text(
                            Money.format(sale.grandTotalCents, cur),
                            fontSize = (baseSp + 4.5f).sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF0F172A)
                        )
                    }
                }

                if (shop.showPaymentBreakdown) {
                    Spacer(Modifier.height(2.dp))
                    if (sale.cashPaidCents > 0L) ReceiptRow("Cash tendered", Money.formatPlain(sale.cashPaidCents), fontSizeSp)
                    if (sale.cardPaidCents > 0L) ReceiptRow("Card paid", Money.formatPlain(sale.cardPaidCents), fontSizeSp)
                    if (sale.bankPaidCents > 0L) ReceiptRow("LankaQR / Bank", Money.formatPlain(sale.bankPaidCents), fontSizeSp)
                    if (sale.changeAmountCents > 0L) ReceiptRow("Change", Money.formatPlain(sale.changeAmountCents), (baseSp + 1.5f).sp, bold = true)
                    if (sale.creditAmountCents > 0L) ReceiptRow("Balance Due", Money.formatPlain(sale.creditAmountCents), (baseSp + 1.5f).sp, bold = true)
                }

                if (shop.showDiscounts && totalDisc > 0L) {
                    Surface(
                        color = Color(0xFFECFDF5),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)
                    ) {
                        Text(
                            text = "★ You Saved ${Money.format(totalDisc, cur)} today!",
                            color = Color(0xFF047857),
                            fontSize = (baseSp - 0.5f).sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }

                DashedLine()
                Text(
                    text = "Items: ${effectiveItems.size}  •  Qty: ${Money.formatQty(totalQty)}",
                    fontSize = (baseSp - 1f).sp,
                    color = Color(0xFF64748B),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = footerText,
                    fontSize = (baseSp - 0.5f).sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF1E293B),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                )
                if (shop.showAppBranding) {
                    Text(
                        "Powered by BILLQIVA",
                        fontSize = 9.sp,
                        color = Color(0xFF94A3B8),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ReceiptRow(left: String, right: String, size: androidx.compose.ui.unit.TextUnit, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(left, fontSize = size, fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.Normal, fontFamily = FontFamily.Monospace, color = Color.Black)
        Text(right, fontSize = size, fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.Normal, fontFamily = FontFamily.Monospace, color = Color.Black)
    }
}

@Composable
private fun DashedLine() {
    Text(
        "- - - - - - - - - - - - - - - - - - - - - - -",
        color = Color(0xFF94A3B8),
        fontSize = 9.sp,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
    )
}
