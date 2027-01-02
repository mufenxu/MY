package cn.pxyb.mycontrol.ui.feature.operations

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.display.AppStatusBadge
import cn.pxyb.mycontrol.ui.components.display.AppStatusSemantic
import cn.pxyb.mycontrol.ui.components.feedback.AppCircularProgressIndicator
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.feature.profile.NetworkCheckResult
import cn.pxyb.mycontrol.ui.feature.profile.NetworkHealth
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.ui.theme.MotionTokens
import cn.pxyb.mycontrol.ui.theme.isReduceMotionEnabled
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun networkCheckSemantic(check: NetworkCheckResult, health: NetworkHealth): AppStatusSemantic = when {
  health.status == "measuring" -> AppStatusSemantic.Info
  check.label == "HTTPS 证书" -> when {
    health.certificateDaysRemaining == null -> AppStatusSemantic.Neutral
    health.certificateDaysRemaining < 0 -> AppStatusSemantic.Error
    health.certificateDaysRemaining < 14 -> AppStatusSemantic.Warning
    else -> AppStatusSemantic.Success
  }
  check.ok -> AppStatusSemantic.Success
  else -> AppStatusSemantic.Error
}

private fun networkCheckSummary(check: NetworkCheckResult, health: NetworkHealth): String = when {
  health.status == "measuring" -> "正在检查…"
  check.label == "HTTPS 证书" -> when (val days = health.certificateDaysRemaining) {
    null -> "未能读取证书有效期"
    else -> when {
      days < 0 -> "已过期约 " + -days + " 天，请尽快续期"
      days == 0L -> "剩余不足 1 天，请尽快核对续期状态"
      else -> "剩余约 $days 天"
    }
  }
  check.ok -> check.detail
  else -> when (check.label) {
    "DNS 解析" -> "本次未能解析平台域名"
    "平台 API" -> "本次平台 API 请求未成功"
    "更新源" -> "本次未能访问主更新源"
    "GitHub 备用源" -> "本次未能访问 GitHub 备用源"
    else -> "本次检查未通过"
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OperationsNetworkOverview(health: NetworkHealth) {
  val measuring = health.status == "measuring"
  val measured = health.checkedAtMillis != null || health.checks.isNotEmpty()
  val incomplete = health.checks.isEmpty() && health.status == "error"
  val semantics = health.checks.map { networkCheckSemantic(it, health) }
  val attentionCount = semantics.count { it != AppStatusSemantic.Success && it != AppStatusSemantic.Info }
  val coreFailure = measured && (!health.dnsOk || !health.apiOk)
  val slow = measured && health.latencyMs?.let { it >= 150 } == true
  val semantic = when {
    measuring -> AppStatusSemantic.Info
    coreFailure || incomplete -> AppStatusSemantic.Error
    attentionCount > 0 || slow -> AppStatusSemantic.Warning
    measured -> AppStatusSemantic.Success
    else -> AppStatusSemantic.Neutral
  }
  val accent = when (semantic) {
    AppStatusSemantic.Success -> ColorTokens.Green
    AppStatusSemantic.Warning -> ColorTokens.Amber
    AppStatusSemantic.Error -> ColorTokens.Red
    else -> ColorTokens.Blue
  }
  val title = when {
    measuring -> "正在检查连接状态"
    incomplete -> "本次检查未完成"
    !measured -> "尚未检查连接状态"
    coreFailure -> "平台连接需要关注"
    attentionCount > 0 -> "主服务可用，$attentionCount 项需关注"
    slow -> "平台可用，响应偏慢"
    health.checks.isNotEmpty() -> "全部检查正常"
    else -> "平台连接正常"
  }
  val subtitle = when {
    measuring -> "正在检查域名解析、接口、更新源与证书"
    incomplete -> "可重新检查以获取连接状态，技术详情中保留了失败原因"
    !measured -> "检查手机到平台、更新源的连通性及证书状态"
    coreFailure -> "请检查网络连接，展开下方项目查看详情"
    attentionCount > 0 -> health.checks.filter {
      networkCheckSemantic(it, health) != AppStatusSemantic.Success
    }.joinToString("、") { it.label } + "需要关注"
    slow -> "平台 API 响应 " + health.latencyMs + "ms"
    else -> "各项连接与证书检查结果如下"
  }

  AppPanel {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
      ) {
        AppIconTile(
          icon = when (semantic) {
            AppStatusSemantic.Success -> Icons.Outlined.CheckCircle
            AppStatusSemantic.Warning -> Icons.Outlined.WarningAmber
            AppStatusSemantic.Error -> Icons.Outlined.ErrorOutline
            else -> Icons.Outlined.Wifi
          },
          tint = accent.foreground,
          background = accent.container,
          modifier = Modifier.size(36.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(title, style = MaterialTheme.typography.titleSmall)
          Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (measuring) AppCircularProgressIndicator(modifier = Modifier.size(18.dp))
      }
      if (!measuring && semantics.isNotEmpty()) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          listOf(
            AppStatusSemantic.Success to "正常",
            AppStatusSemantic.Error to "失败",
            AppStatusSemantic.Warning to "提醒",
            AppStatusSemantic.Neutral to "待确认",
          ).forEach { (status, label) ->
            val count = semantics.count { it == status }
            if (count > 0) AppStatusBadge("$count 项$label", status)
          }
        }
      }
      if (!measuring) {
        health.checkedAtMillis?.let { checkedAt ->
          Text(
            text = "检查于 " + DateTimeFormatter.ofPattern("MM-dd HH:mm")
              .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(checkedAt)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (health.checks.isEmpty() && !health.message.isNullOrBlank()) {
          NetworkTechnicalDetails(health.message)
        }
      }
    }
  }
}

@Composable
internal fun OperationsNetworkChecks(health: NetworkHealth) {
  AppPanel {
    Column {
      health.checks.forEachIndexed { index, check ->
        if (index > 0) AppDivider(paddingStart = 16.dp, paddingEnd = 16.dp)
        OperationsNetworkCheckRow(check, health)
      }
    }
  }
}

@Composable
private fun OperationsNetworkCheckRow(check: NetworkCheckResult, health: NetworkHealth) {
  var expanded by rememberSaveable(check.label, health.checkedAtMillis) { mutableStateOf(false) }
  val reduceMotion = isReduceMotionEnabled()
  val measuring = health.status == "measuring"
  val semantic = networkCheckSemantic(check, health)
  val label = when (semantic) {
    AppStatusSemantic.Success -> "正常"
    AppStatusSemantic.Warning -> "即将到期"
    AppStatusSemantic.Neutral -> "未确认"
    AppStatusSemantic.Info -> "检查中"
    AppStatusSemantic.Error -> when (check.label) {
      "DNS 解析" -> "解析失败"
      "平台 API" -> "请求失败"
      "HTTPS 证书" -> "已过期"
      else -> "访问失败"
    }
  }
  Column {
    AppActionRow(
      title = check.label,
      subtitle = networkCheckSummary(check, health),
      modifier = Modifier.clip(MaterialTheme.shapes.small).semantics {
        stateDescription = if (expanded && !measuring) "已展开" else "已收起"
      },
      enabled = !measuring,
      onClick = { expanded = !expanded },
      leadingContent = {
        if (measuring) {
          AppCircularProgressIndicator(modifier = Modifier.size(20.dp))
        } else {
          Icon(
            imageVector = when (semantic) {
              AppStatusSemantic.Success -> Icons.Outlined.CheckCircle
              AppStatusSemantic.Warning -> Icons.Outlined.WarningAmber
              AppStatusSemantic.Neutral -> Icons.Outlined.Info
              else -> Icons.Outlined.ErrorOutline
            },
            contentDescription = null,
            tint = when (semantic) {
              AppStatusSemantic.Success -> ColorTokens.Green.foreground
              AppStatusSemantic.Warning -> ColorTokens.Amber.foreground
              AppStatusSemantic.Error -> ColorTokens.Red.foreground
              else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(20.dp),
          )
        }
      },
      trailingContent = {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
          AppStatusBadge(label, semantic)
          Icon(
            imageVector = if (expanded && !measuring) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      },
    )
    AnimatedVisibility(
      visible = expanded && !measuring,
      enter = if (reduceMotion) EnterTransition.None else {
        expandVertically(animationSpec = MotionTokens.standardTween()) + fadeIn(animationSpec = MotionTokens.standardTween())
      },
      exit = if (reduceMotion) ExitTransition.None else {
        shrinkVertically(animationSpec = MotionTokens.exitTween()) + fadeOut(animationSpec = MotionTokens.exitTween())
      },
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(start = 48.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = when {
            semantic == AppStatusSemantic.Warning -> "证书临近到期，建议安排续期并核对自动续期状态。"
            semantic == AppStatusSemantic.Neutral -> "本次未能确认有效期，可稍后重新检查。"
            semantic == AppStatusSemantic.Success -> "本次检查通过。"
            check.label == "HTTPS 证书" -> "证书已过期，请尽快续期并检查服务端证书配置。"
            else -> "本次检查未通过，可检查网络或服务状态后重新检查。"
          },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        NetworkTechnicalDetails(check.detail)
      }
    }
  }
}

@Composable
private fun NetworkTechnicalDetails(detail: String) {
  var expanded by rememberSaveable(detail) { mutableStateOf(false) }
  AppSecondaryButton(
    text = if (expanded) "收起技术详情" else "技术详情",
    onClick = { expanded = !expanded },
    compact = true,
    height = 36.dp,
  )
  if (expanded) {
    AppInsetPanel {
      SelectionContainer {
        Text(
          text = detail,
          modifier = Modifier.fillMaxWidth().padding(12.dp),
          style = MaterialTheme.typography.bodySmall,
          fontFamily = FontFamily.Monospace,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
