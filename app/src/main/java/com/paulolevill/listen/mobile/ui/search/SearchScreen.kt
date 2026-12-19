
package com.paulolevill.listen.mobile.ui.search

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val SearchBackground = Color(0xFF09090B)
private val SearchSurface = Color(0xFF141416)
private val SearchSurfaceHigh = Color(0xFF1C1C20)
private val SearchBorder = Color(0xFF2E2E33)
private val SearchText = Color.White
private val SearchMuted = Color(0xFFA1A1AA)

@Composable
fun SearchScreen(
    recentSearches: List<String>,
    onBack: () -> Unit,
    onSearchSubmitted: (String) -> Unit,
    onRemoveRecentSearch: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf<String?>(null) }

    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current

    val statusBarHeight = with(density) {
        WindowInsets.statusBars.getTop(this).toDp()
    }

    val normalizedQuery = query.trim()

    fun submitSearch(value: String = normalizedQuery) {
        val search = value.trim()
        if (search.isBlank()) return

        query = search
        submittedQuery = search
        onSearchSubmitted(search)
        focusManager.clearFocus()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SearchBackground)
    ) {
        // Topbar: fundo estendido até a região da barra de status.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = -statusBarHeight)
                .background(SearchSurface)
                .padding(top = statusBarHeight)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 8.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    SearchIcon(
                        type = SearchIconType.Back,
                        color = SearchText,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(SearchSurface)
                        .border(
                            1.dp,
                            SearchBorder,
                            RoundedCornerShape(50)
                        )
                        .padding(horizontal = 15.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SearchIcon(
                        type = SearchIconType.Search,
                        color = SearchMuted,
                        modifier = Modifier.size(19.dp)
                    )

                    Spacer(modifier = Modifier.size(10.dp))

                    BasicTextField(
                        value = query,
                        onValueChange = {
                            query = it
                            submittedQuery = null
                        },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        textStyle = TextStyle(
                            color = SearchText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal
                        ),
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Search
                        ),
                        keyboardActions = KeyboardActions(
                            onSearch = { submitSearch() }
                        ),
                        decorationBox = { innerTextField ->
                            Box {
                                if (query.isEmpty()) {
                                    Text(
                                        text = "O que você quer ouvir?",
                                        color = SearchMuted,
                                        fontSize = 14.sp
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )

                    if (query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable {
                                    query = ""
                                    submittedQuery = null
                                    focusManager.clearFocus()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            SearchIcon(
                                type = SearchIconType.Close,
                                color = SearchMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Conteúdo da busca permanece independente da topbar.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Spacer(modifier = Modifier.height(30.dp))

            when {
                normalizedQuery.isBlank() -> {
                    RecentSearchesSection(
                        searches = recentSearches,
                        onSearchClick = { search ->
                            query = search
                            submitSearch(search)
                        },
                        onRemoveClick = onRemoveRecentSearch
                    )
                }

                submittedQuery == null -> {
                    Text(
                        text = "Buscar",
                        color = SearchMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { submitSearch() }
                            .background(SearchSurface)
                            .padding(
                                horizontal = 14.dp,
                                vertical = 15.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SearchIcon(
                            type = SearchIconType.Search,
                            color = SearchMuted,
                            modifier = Modifier.size(19.dp)
                        )

                        Text(
                            text = "Buscar por \"$normalizedQuery\"",
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 12.dp),
                            color = SearchText,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                else -> {
                    SearchResultsPlaceholder(query = submittedQuery!!)
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun RecentSearchesSection(
    searches: List<String>,
    onSearchClick: (String) -> Unit,
    onRemoveClick: (String) -> Unit
) {
    Column {
        Text(
            text = "Recentes",
            color = SearchText,
            fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(5.dp))

        Text(
            text = "Histórico local",
            color = SearchMuted,
            fontSize = 12.sp
        )

        Spacer(modifier = Modifier.height(18.dp))

        if (searches.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 34.dp, bottom = 30.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(SearchSurfaceHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        SearchIcon(
                            type = SearchIconType.History,
                            color = SearchMuted,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "Suas pesquisas aparecerão aqui",
                        color = SearchText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )

                    Spacer(modifier = Modifier.height(5.dp))

                    Text(
                        text = "Pesquise por músicas e artistas para começar.",
                        color = SearchMuted,
                        fontSize = 11.sp
                    )
                }
            }
        } else {
            searches.forEach { search ->
                RecentSearchRow(
                    search = search,
                    onClick = { onSearchClick(search) },
                    onRemoveClick = { onRemoveClick(search) }
                )
            }
        }
    }
}

@Composable
private fun RecentSearchRow(
    search: String,
    onClick: () -> Unit,
    onRemoveClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(58.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(SearchSurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                SearchIcon(
                    type = SearchIconType.History,
                    color = SearchMuted,
                    modifier = Modifier.size(19.dp)
                )
            }

            Text(
                text = search,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
                color = SearchText,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onRemoveClick),
            contentAlignment = Alignment.Center
        ) {
            SearchIcon(
                type = SearchIconType.Close,
                color = SearchMuted,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun SearchResultsPlaceholder(query: String) {
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "Resultados",
            color = SearchText,
            fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(20.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(SearchSurface)
                .padding(horizontal = 20.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                SearchIcon(
                    type = SearchIconType.Search,
                    color = SearchMuted,
                    modifier = Modifier.size(28.dp)
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Busca por \"$query\"",
                    color = SearchText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Spacer(modifier = Modifier.height(7.dp))

                Text(
                    text = "O catálogo será conectado nesta etapa do projeto. Seus resultados aparecerão aqui quando a API estiver disponível.",
                    color = SearchMuted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            }
        }
    }
}

private enum class SearchIconType {
    Back,
    Search,
    Close,
    History
}

@Composable
private fun SearchIcon(
    type: SearchIconType,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()

        when (type) {
            SearchIconType.Search -> {
                drawCircle(
                    color = color,
                    radius = size.width * 0.29f,
                    center = androidx.compose.ui.geometry.Offset(
                        size.width * 0.40f,
                        size.height * 0.40f
                    ),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = stroke
                    )
                )

                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.62f,
                        size.height * 0.62f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.88f,
                        size.height * 0.88f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }

            SearchIconType.Back -> {
                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.78f,
                        size.height * 0.50f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.22f,
                        size.height * 0.50f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )

                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.22f,
                        size.height * 0.50f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.48f,
                        size.height * 0.23f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )

                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.22f,
                        size.height * 0.50f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.48f,
                        size.height * 0.77f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }

            SearchIconType.Close -> {
                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.25f,
                        size.height * 0.25f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.75f,
                        size.height * 0.75f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )

                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.75f,
                        size.height * 0.25f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.25f,
                        size.height * 0.75f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }

            SearchIconType.History -> {
                drawArc(
                    color = color,
                    startAngle = -45f,
                    sweepAngle = 300f,
                    useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(
                        size.width * 0.12f,
                        size.height * 0.12f
                    ),
                    size = androidx.compose.ui.geometry.Size(
                        size.width * 0.76f,
                        size.height * 0.76f
                    ),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = stroke
                    )
                )

                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.50f,
                        size.height * 0.28f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.50f,
                        size.height * 0.51f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )

                drawLine(
                    color = color,
                    start = androidx.compose.ui.geometry.Offset(
                        size.width * 0.50f,
                        size.height * 0.51f
                    ),
                    end = androidx.compose.ui.geometry.Offset(
                        size.width * 0.68f,
                        size.height * 0.62f
                    ),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
