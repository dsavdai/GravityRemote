package com.antigravity.remote.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.model.ConnectionHealth
import com.antigravity.remote.ui.theme.AntigravityBrandMark
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.LiveStatusDot
import com.antigravity.remote.ui.theme.LocalSurfaceTokens

/**
 * 首页顶部品牌与状态栏（对应 iOS WorkspaceGlassHeaderBar，Material 3 柔雾胶囊平替）
 */
@Composable
fun WorkspaceHeaderBar(
    health: ConnectionHealth,
    hostLabel: String,
    isLoading: Boolean,
    onTapConnection: () -> Unit,
    onTapReconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AntigravityBrandMark(
            iconSize = 24.dp,
            showWordmark = true,
            modifier = Modifier.padding(start = 4.dp)
        )

        // 右侧控制区通过 weight(1f) 吸收剩余宽度，内部先预留正圆刷新按钮，再让主机胶囊弹性省略
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .widthIn(max = 180.dp)
                    .shadow(elevation = if (tokens.isDark) 4.dp else 2.dp, shape = CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(tokens.pillSurface)
                    .border(0.75.dp, tokens.pillBorder, CircleShape)
                    .clickable(onClick = onTapConnection)
                    .padding(horizontal = 11.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LiveStatusDot(
                    color = AntigravityColors.statusColor(health, tokens.secondaryText),
                    isPulsing = health is ConnectionHealth.Connecting || isLoading
                )
                Text(
                    text = hostLabel,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = tokens.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .shadow(elevation = if (tokens.isDark) 4.dp else 2.dp, shape = CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(tokens.pillSurface)
                    .border(0.75.dp, tokens.pillBorder, CircleShape)
                    .clickable(onClick = onTapReconnect),
                contentAlignment = Alignment.Center
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = AntigravityColors.BrandBlue
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新数据与连接",
                        tint = tokens.primaryText,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}
