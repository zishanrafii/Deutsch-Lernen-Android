package com.deutsch.lernen

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

/** All banners are 16:9 (1280x720 WebP in res/drawable-nodpi, so they are never density-scaled). */
private const val BANNER_RATIO = 16f / 9f
private val BANNER_RADIUS = 16.dp
private val BANNER_MAX_WIDTH = 640.dp
private const val AUTO_ADVANCE_MS = 5_000L

/**
 * Widest a banner may be. On phones in portrait this is the full content width (capped at 640dp for tablets);
 * in landscape it is limited by the screen height so a banner never fills the whole screen.
 */
@Composable
private fun bannerMaxWidth(): Dp {
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    return min(BANNER_MAX_WIDTH, screenHeight * 0.62f * BANNER_RATIO)
}

/** One banner image: 16:9, rounded corners, never stretched or cropped. Clickable only when [onClick] is given. */
@Composable
fun PromotionalBanner(
    @DrawableRes image: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(BANNER_RADIUS)
        var m = Modifier.widthIn(max = bannerMaxWidth()).fillMaxWidth().aspectRatio(BANNER_RATIO).clip(shape)
        if (onClick != null) m = m.clickable(onClickLabel = "Open", role = Role.Button, onClick = onClick)
        Image(
            painter = painterResource(image),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = m
        )
    }
}

/** Banner shown at the top of a learning module's landing list. Visual only: the call-to-action is already the module itself. */
@Composable
fun ModuleHeroBanner(@DrawableRes image: Int, contentDescription: String, modifier: Modifier = Modifier) {
    PromotionalBanner(image, contentDescription, modifier.padding(bottom = 4.dp))
}

private data class Slide(@DrawableRes val image: Int, val description: String, val route: String)

// Welcome → the existing Lernreise module ("Your journey to fluency starts here");
// Daily goal → the existing Daily Challenge screen.
private val SLIDES = listOf(
    Slide(R.drawable.banner_welcome, "Welcome to Deutsch Lernen. Learn German from A1 to C2. Opens the learning journey.", "lernreise"),
    Slide(R.drawable.banner_daily_goal, "Daily Learning Goal. Small steps, big progress. Opens today's challenge.", "challenge")
)

/** Dashboard carousel: auto-advances every 5s, swipeable, paused while the app is in the background or the user is dragging. */
@Composable
fun DashboardBannerCarousel(onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val pager = rememberPagerState { SLIDES.size }
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed = true else if (event == Lifecycle.Event.ON_PAUSE) resumed = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val dragging by pager.interactionSource.collectIsDraggedAsState()
    // Restarts (and so resets the 5s timer) after every page change, resume or drag end.
    LaunchedEffect(resumed, dragging, pager.currentPage) {
        if (!resumed || dragging) return@LaunchedEffect
        delay(AUTO_ADVANCE_MS)
        pager.animateScrollToPage((pager.currentPage + 1) % SLIDES.size, animationSpec = tween(durationMillis = 600))
    }

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            HorizontalPager(
                state = pager,
                pageSpacing = 12.dp,
                modifier = Modifier.widthIn(max = bannerMaxWidth()).fillMaxWidth().aspectRatio(BANNER_RATIO).clip(RoundedCornerShape(BANNER_RADIUS)),
                key = { SLIDES[it].route }
            ) { page ->
                val s = SLIDES[page]
                Image(
                    painter = painterResource(s.image),
                    contentDescription = s.description,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().clickable(onClickLabel = "Open", role = Role.Button) { onOpen(s.route) }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        PagerDots(pager)
    }
}

/** Reads the page in its own scope so only the dots recompose when the page changes. */
@Composable
private fun PagerDots(pager: PagerState) {
    val current = pager.currentPage
    Row(
        Modifier.semantics { contentDescription = "Banner ${current + 1} of ${SLIDES.size}" },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(SLIDES.size) { i ->
            Box(
                Modifier.height(6.dp).width(if (i == current) 18.dp else 6.dp).clip(CircleShape)
                    .background(if (i == current) Gold else Muted.copy(alpha = .5f))
            )
        }
    }
}
