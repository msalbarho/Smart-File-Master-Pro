package com.smartfilemaster.pro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.data.FileRepository
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.ui.components.FileTypeIcon
import com.smartfilemaster.pro.ui.components.StorageRootBadgeIcon
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import java.io.File

@Composable
fun FavoritesScreen(
    favoritePaths: Set<String>,
    storageRoots: List<StorageRoot>,
    fileRepository: FileRepository,
    onOpenItem: (FileItem) -> Unit,
    onOpenStorageRoot: (StorageRoot) -> Unit,
    onRemoveFavorite: (String) -> Unit,
) {
    val appColors = LocalAppColors.current
    val favoriteItems = remember(favoritePaths) {
        favoritePaths
            .map { File(it) }
            .filter { it.exists() }
            .map { fileRepository.buildFileItem(it, showHidden = true) }
            .sortedWith(compareBy<FileItem> { !it.isDirectory }.thenBy { it.name })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appColors.background),
    ) {
        Surface(color = appColors.topBar, contentColor = appColors.onTopBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.nav_favorites),
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 19.sp,
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(appColors.listSurface),
        ) {
            item(key = "header_roots") {
                Text(
                    text = stringResource(R.string.ui_storage_locations),
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                    color = appColors.activeAccent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(appColors.background)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }

            items(storageRoots, key = { "fav_root_${it.path}" }) { root ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable { onOpenStorageRoot(root) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StorageRootBadgeIcon(root = root, size = 30.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = root.title,
                            fontFamily = NotoSansArabicFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = appColors.textPrimary,
                        )
                        if (root.totalBytes > 0L) {
                            Text(
                                text = stringResource(R.string.ui_storage_available, FileFormatters.formatSize(root.availableBytes), FileFormatters.formatSize(root.totalBytes)),
                                fontFamily = NotoSansArabicFontFamily,
                                fontSize = 12.sp,
                                color = appColors.textSecondary,
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
            }

            item(key = "header_bookmarks") {
                Text(
                    text = stringResource(R.string.ui_favorites_count, favoriteItems.size),
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                    color = appColors.activeAccent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(appColors.background)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }

            if (favoriteItems.isEmpty()) {
                item(key = "empty_favs") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp, horizontal = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.StarOutline,
                                contentDescription = null,
                                tint = appColors.folderGold,
                                modifier = Modifier.size(44.dp),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.ui_favorites_hint),
                                fontFamily = NotoSansArabicFontFamily,
                                fontSize = 13.sp,
                                color = appColors.textSecondary,
                            )
                        }
                    }
                }
            } else {
                items(favoriteItems, key = { "fav_${it.path}" }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable { onOpenItem(item) }
                            .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FileTypeIcon(item = item, size = 34.dp, isFavoriteFolder = item.isDirectory)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.name,
                                fontFamily = RobotoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                color = appColors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(textDirection = TextDirection.Content),
                            )
                            Text(
                                text = item.path,
                                fontFamily = RobotoFontFamily,
                                fontSize = 11.5.sp,
                                color = appColors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(textDirection = TextDirection.Ltr),
                            )
                        }
                        IconButton(onClick = { onRemoveFavorite(item.path) }) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = stringResource(R.string.action_remove_favorite),
                                tint = appColors.folderGold,
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
                }
            }
        }
    }
}
