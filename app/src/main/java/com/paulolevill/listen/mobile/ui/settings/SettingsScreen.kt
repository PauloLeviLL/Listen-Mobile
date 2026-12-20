package com.paulolevill.listen.mobile.ui.settings

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val SettingsBackground = Color(0xFF0E0E0E)
private val SettingsSurface = Color(0xFF141416)
private val SettingsSurfaceElevated = Color(0xFF1C1C20)
private val SettingsBorder = Color(0xFF2A2A2F)
private val SettingsText = Color.White
private val SettingsMuted = Color(0xFFA1A1AA)

private data class SettingsCategoryMeta(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val keywords: List<String>
)

private val SettingsCategories = listOf(
    SettingsCategoryMeta(
        id = "account",
        title = "Conta",
        subtitle = "Sessão e armazenamento local",
        icon = Icons.Default.Person,
        keywords = listOf("conta", "perfil", "sessão", "autenticação", "login", "local")
    ),
    SettingsCategoryMeta(
        id = "playback",
        title = "Reprodução",
        subtitle = "Volume padrão • Reduzir animações",
        icon = Icons.Default.PlayArrow,
        keywords = listOf(
            "reprodução",
            "volume",
            "som",
            "áudio",
            "animações",
            "reduzir",
            "movimento",
            "shader"
        )
    ),
    SettingsCategoryMeta(
        id = "privacy",
        title = "Privacidade e social",
        subtitle = "Sessão local • Playlists",
        icon = Icons.Default.Lock,
        keywords = listOf("privacidade", "social", "amigos", "playlist", "pública", "privada")
    ),
    SettingsCategoryMeta(
        id = "media_quality",
        title = "Qualidade de mídia",
        subtitle = "Capacidades do player local",
        icon = Icons.Default.GraphicEq,
        keywords = listOf("qualidade", "mídia", "áudio", "exoplayer", "reprodução local")
    ),
    SettingsCategoryMeta(
        id = "about",
        title = "Informações e suporte",
        subtitle = "Versão instalada • Política de privacidade",
        icon = Icons.Default.Info,
        keywords = listOf("informações", "suporte", "versão", "sobre", "aplicativo")
    )
)

@Composable
fun SettingsScreen(
    defaultVolume: Float,
    reduceMotion: Boolean,
    onDefaultVolumeChange: (Float) -> Unit,
    onReduceMotionChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onSignOut: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val appVersion = remember(context) {
        getAppVersionName(context)
    }

    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var expandedCategoryId by remember { mutableStateOf<String?>("playback") }

    val normalizedQuery = searchQuery.trim().lowercase()

    val filteredCategories = remember(normalizedQuery) {
        if (normalizedQuery.isBlank()) {
            SettingsCategories
        } else {
            SettingsCategories.filter { category ->
                category.title.lowercase().contains(normalizedQuery) ||
                        category.subtitle.lowercase().contains(normalizedQuery) ||
                        category.keywords.any { keyword ->
                            keyword.lowercase().contains(normalizedQuery)
                        }
            }
        }
    }

    LaunchedEffect(filteredCategories) {
        if (expandedCategoryId != null && filteredCategories.none { it.id == expandedCategoryId }) {
            expandedCategoryId = null
        }
    }

    BackHandler(onBack = onBack)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SettingsBackground)
    ) {
        // Cabeçalho no estilo da referência
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SettingsSurface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (searchOpen) {
                                searchOpen = false
                                searchQuery = ""
                            } else {
                                onBack()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = "Voltar",
                        tint = SettingsText,
                        modifier = Modifier.size(23.dp)
                    )
                }

                if (searchOpen) {
                    Spacer(modifier = Modifier.width(6.dp))

                    SettingsInlineSearchField(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Text(
                        text = "Configurações",
                        color = SettingsText,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable { searchOpen = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Buscar configurações",
                            tint = SettingsText,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = 28.dp)
        ) {
            if (filteredCategories.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Nenhuma configuração encontrada",
                            color = SettingsText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Tente buscar por volume, animações, conta ou versão.",
                            color = SettingsMuted,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                filteredCategories.forEach { category ->
                    val isExpanded = expandedCategoryId == category.id

                    SettingsCategoryRow(
                        meta = category,
                        expanded = isExpanded,
                        reduceMotion = reduceMotion,
                        onToggle = {
                            expandedCategoryId = if (isExpanded) null else category.id
                        }
                    ) {
                        when (category.id) {
                            "account" -> {
                                SettingsInfoBlock(
                                    title = "Modo local ativo",
                                    description = "Nenhuma conta está conectada. Suas playlists e preferências ficam armazenadas apenas neste dispositivo."
                                )
                            }

                            "playback" -> {
                                SettingsVolumeControl(
                                    volume = defaultVolume,
                                    onVolumeChange = onDefaultVolumeChange
                                )

                                HorizontalDivider(
                                    color = SettingsBorder,
                                    thickness = 1.dp,
                                    modifier = Modifier.padding(vertical = 12.dp)
                                )

                                SettingsSwitchRow(
                                    title = "Reduzir animações",
                                    description = "Pausa a animação contínua do fundo e simplifica transições de interface.",
                                    checked = reduceMotion,
                                    onCheckedChange = onReduceMotionChange
                                )
                            }

                            "privacy" -> {
                                SettingsInfoBlock(
                                    title = "Sem controles globais disponíveis",
                                    description = "Recursos sociais e de atividade em grupo ainda não estão disponíveis. A visibilidade pública ou privada pode ser ajustada individualmente em cada playlist."
                                )
                            }

                            "media_quality" -> {
                                SettingsInfoBlock(
                                    title = "Reprodução local direta",
                                    description = "O aplicativo reproduz áudio local diretamente via ExoPlayer, sem seleção de taxa de bits ou downloads offline configuráveis."
                                )
                            }

                            "about" -> {
                                SettingsKeyValueRow(
                                    label = "Versão instalada",
                                    value = appVersion
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Botão Sair em pílula branca no final
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Button(
                    onClick = onSignOut,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF0E0E0E)
                    ),
                    modifier = Modifier.height(44.dp)
                ) {
                    Text(
                        text = "Sair",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsInlineSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(SettingsSurfaceElevated)
            .border(1.dp, SettingsBorder, RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = SettingsMuted,
            modifier = Modifier.size(18.dp)
        )

        Spacer(modifier = Modifier.width(8.dp))

        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            cursorBrush = SolidColor(SettingsText),
            textStyle = TextStyle(
                color = SettingsText,
                fontSize = 14.sp
            ),
            decorationBox = { innerTextField ->
                Box {
                    if (query.isEmpty()) {
                        Text(
                            text = "Buscar configurações",
                            color = SettingsMuted,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
            }
        )

        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .clickable { onQueryChange("") },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "×",
                    color = SettingsMuted,
                    fontSize = 18.sp
                )
            }
        }
    }
}

@Composable
private fun SettingsCategoryRow(
    meta: SettingsCategoryMeta,
    expanded: Boolean,
    reduceMotion: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(200, easing = FastOutSlowInEasing),
        label = "settingsChevronRotation"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = meta.icon,
                contentDescription = null,
                tint = SettingsText,
                modifier = Modifier.size(24.dp)
            )

            Spacer(modifier = Modifier.width(18.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = meta.title,
                    color = SettingsText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = meta.subtitle,
                    color = SettingsMuted,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = if (expanded) "Recolher" else "Expandir",
                tint = SettingsMuted,
                modifier = Modifier
                    .size(20.dp)
                    .rotate(chevronRotation)
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = if (reduceMotion) {
                EnterTransition.None
            } else {
                expandVertically(
                    animationSpec = tween(220, easing = FastOutSlowInEasing)
                ) + fadeIn(animationSpec = tween(180))
            },
            exit = if (reduceMotion) {
                ExitTransition.None
            } else {
                shrinkVertically(
                    animationSpec = tween(180, easing = FastOutSlowInEasing)
                ) + fadeOut(animationSpec = tween(150))
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 62.dp, end = 20.dp, bottom = 14.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SettingsSurfaceElevated)
                    .border(1.dp, SettingsBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsVolumeControl(
    volume: Float,
    onVolumeChange: (Float) -> Unit
) {
    val percentage = (volume.coerceIn(0f, 1f) * 100f).roundToInt()

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Volume padrão",
                color = SettingsText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )

            Text(
                text = "$percentage%",
                color = SettingsText,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = "Ajusta o ganho de áudio do player sem alterar o volume do sistema.",
            color = SettingsMuted,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )

        Spacer(modifier = Modifier.height(6.dp))

        Slider(
            value = volume.coerceIn(0f, 1f),
            onValueChange = onVolumeChange,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = SettingsBorder
            )
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = SettingsText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = description,
                color = SettingsMuted,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF0E0E0E),
                checkedTrackColor = Color.White,
                uncheckedThumbColor = SettingsMuted,
                uncheckedTrackColor = SettingsSurface,
                uncheckedBorderColor = SettingsBorder
            )
        )
    }
}

@Composable
private fun SettingsInfoBlock(
    title: String,
    description: String
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = SettingsText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = description,
            color = SettingsMuted,
            fontSize = 12.sp,
            lineHeight = 18.sp
        )
    }
}

@Composable
private fun SettingsKeyValueRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = SettingsText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )

        Text(
            text = value,
            color = SettingsMuted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun getAppVersionName(context: Context): String {
    return try {
        val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        packageInfo.versionName?.takeIf { it.isNotBlank() } ?: "Indisponível"
    } catch (_: Exception) {
        "Indisponível"
    }
}