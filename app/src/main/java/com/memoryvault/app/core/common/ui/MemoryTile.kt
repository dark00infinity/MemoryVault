package com.memoryvault.app.core.common.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.memoryvault.app.core.domain.model.MemoryType
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.memoryvault.app.core.data.repository.ThumbnailStore
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryOrigin

/** Where the screens get the small pictures of saved photos (provided once, by the main activity). */
val LocalThumbnails = compositionLocalOf<ThumbnailStore?> { null }

/**
 * What stands for a saved item in a tile: the photo itself for a picture, or an icon on the colour of its kind (and for a
 * picture while it is being made). It fills the space it is given.
 */
@Composable
fun MemoryPicture(memory: MemoryItem, modifier: Modifier = Modifier, iconSize: Dp = 32.dp) {
    val store = LocalThumbnails.current
    val picture by produceState<ImageBitmap?>(initialValue = null, memory.id, memory.localPath) {
        value = store?.get(memory)?.asImageBitmap()
    }
    Box(
        modifier = modifier.background(accentFor(memory.type, memory.origin == MemoryOrigin.NOTE)),
        contentAlignment = Alignment.Center,
    ) {
        val image = picture
        if (image != null) {
            Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.matchParentSize())
        } else if (memory.type == MemoryType.TEXT && memory.extractedText.isNotBlank() && iconSize >= 36.dp) {
            // A note or text file shows its first words, like a sticky note, instead of a blank icon.
            Text(
                text = memory.extractedText.trim().take(220),
                modifier = Modifier.matchParentSize().padding(14.dp),
                color = Bento.Ink,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Icon(
                imageVector = memoryTypeIcon(memory.type),
                contentDescription = null,
                tint = Bento.Ink,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/** A small outlined square for a list row. */
@Composable
fun MemoryTile(memory: MemoryItem, size: Dp = 56.dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    MemoryPicture(
        memory = memory,
        iconSize = size / 2,
        modifier = modifier
            .size(size)
            .clip(shape)
            .border(2.dp, MaterialTheme.colorScheme.outline, shape),
    )
}
