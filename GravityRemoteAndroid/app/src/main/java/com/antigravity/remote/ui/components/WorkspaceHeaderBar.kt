package com.antigravity.remote.ui.components

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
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
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AntigravityBrandMark(
            iconSize = 24.dp,
            showWordmark = LocalConfiguration.current.screenWidthDp >= 380 && LocalDensity.current.fontScale <= 1.25f,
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
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer)

                    .clickable(onClickLabel = "????", role = Role.Button, onClick = onTapConnection)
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
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .size(48.dp)

                    .clip(CircleShape)
                    .background(tokens.primaryActionBg)

                    .clickable(onClickLabel = "???????", role = Role.Button, onClick = onTapReconnect),
                contentAlignment = Alignment.Center
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = tokens.primaryActionContent
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新数据与连接",
                        tint = tokens.primaryActionContent,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}
