package com.shadowbooks.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AssignmentTurnedIn
import androidx.compose.material.icons.filled.PlayCircle
import com.shadowbooks.BuildConfig
import com.shadowbooks.video.supportsVideoLessons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shadowbooks.R
import com.shadowbooks.data.Book

private val BookDetailNight = Color(0xFF071326)
private val BookDetailCard = Color(0xFF10283B)
private val BookDetailCyan = Color(0xFF65D4FA)
private val BookDetailGold = Color(0xFFFFC86B)
private val BookDetailFont = FontFamily(
    Font(R.font.tajawal_regular),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold),
)

@Composable
fun BookDetailScreen(
    book: Book,
    onBack: () -> Unit,
    onOpenBook: () -> Unit,
    onSummaries: () -> Unit,
    onExams: () -> Unit,
    onAutomaticTest: () -> Unit,
    onVideos: () -> Unit = {},
    onLibrary: () -> Unit,
    onTimetable: () -> Unit,
    onDevicePdfs: () -> Unit,
    onStore: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().background(BookDetailNight).safeDrawingPadding(),
    ) {
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth(),
        ) {
            val coverHeight = minOf(maxHeight * 0.46f, 370.dp).coerceAtLeast(220.dp)
            val cover = painterResource(book.coverRes)
            val coverAspect = cover.intrinsicSize.width / cover.intrinsicSize.height
            val coverWidth = minOf(280.dp, coverHeight * coverAspect)

            Column(
                Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().height(58.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع",
                            tint = Color.White,
                        )
                    }
                    Text(
                        text = book.title,
                        modifier = Modifier.weight(1f),
                        color = Color.White,
                        fontFamily = BookDetailFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 19.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.width(48.dp))
                }

                Box(
                    Modifier.fillMaxWidth().height(coverHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = cover,
                        contentDescription = "فتح كتاب ${book.title}",
                        modifier = Modifier.width(coverWidth)
                            .height(coverHeight)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(role = Role.Button, onClickLabel = "فتح الكتاب", onClick = onOpenBook),
                        contentScale = ContentScale.Fit,
                    )
                }

                Spacer(Modifier.height(18.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BookDetailActionCard(
                        title = "الملخصات",
                        icon = Icons.Filled.Description,
                        accent = BookDetailGold,
                        modifier = Modifier.weight(1f),
                        onClick = onSummaries,
                    )
                    BookDetailActionCard(
                        title = "الاختبارات",
                        icon = Icons.Filled.AssignmentTurnedIn,
                        accent = BookDetailCyan,
                        modifier = Modifier.weight(1f),
                        onClick = onExams,
                    )
                }
                Spacer(Modifier.height(12.dp))
                BookDetailAutomaticTestCard(
                    enabled = true,
                    onClick = onAutomaticTest,
                )
                if (BuildConfig.BUILD_TYPE == "trial" && supportsVideoLessons(book.number)) {
                    Spacer(Modifier.height(12.dp))
                    BookDetailActionCard(title = "الشرح عبر الفيديو", icon = Icons.Filled.PlayCircle,
                        accent = BookDetailCyan, modifier = Modifier.fillMaxWidth(), onClick = onVideos)
                }
                Spacer(Modifier.height(16.dp))
            }
        }

        // The book page is a library subpage; keep the other navigation destinations unchanged.
        HomeBottomNavigation(
            selected = HomeTab.Library,
            onLibrary = onLibrary,
            onTimetable = onTimetable,
            onDevicePdfs = onDevicePdfs,
            onStore = onStore,
        )
    }
}

@Composable
private fun BookDetailAutomaticTestCard(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier.fillMaxWidth().height(74.dp)
            .clip(shape)
            .background(BookDetailCard)
            .border(1.dp, Color(0xFF344A62), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Bolt,
            contentDescription = null,
            tint = Color(0xFF8FA6BC),
            modifier = Modifier.height(30.dp).width(30.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = "الاختبار الآلي",
            modifier = Modifier.weight(1f),
            color = Color(0xFFD4DEEA),
            fontFamily = BookDetailFont,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
        )
        Text(
            text = if (enabled) "النماذج" else "قريبًا",
            color = if (enabled) BookDetailCyan else BookDetailGold,
            fontFamily = BookDetailFont,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            modifier = Modifier.clip(RoundedCornerShape(50))
                .background((if (enabled) BookDetailCyan else BookDetailGold).copy(alpha = 0.12f))
                .padding(horizontal = 11.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun BookDetailActionCard(
    title: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier.height(154.dp)
            .clip(shape)
            .background(BookDetailCard)
            .border(1.2.dp, accent.copy(alpha = 0.78f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.height(46.dp).width(46.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = title,
            color = Color.White,
            fontFamily = BookDetailFont,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 20.sp,
            textAlign = TextAlign.Center,
        )
    }
}
