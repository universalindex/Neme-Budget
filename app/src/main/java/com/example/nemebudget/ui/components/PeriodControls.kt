package com.example.nemebudget.ui.components

import android.R.attr.visible
import android.app.DatePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Calendar

@Composable
fun Modifier.periodSwipe(onPrevious: () -> Unit, onNext: () -> Unit): Modifier {
    val density = LocalDensity.current
    val thresholdPx = remember(density) { with(density) { 48.dp.toPx() } }
    var totalDrag by remember { mutableFloatStateOf(0f) }

    return this.pointerInput(onPrevious, onNext) {
        detectHorizontalDragGestures(
            onHorizontalDrag = { change, amount ->
                totalDrag += amount
                change.consume()
            },
            onDragEnd = {
                when {
                    totalDrag <= -thresholdPx -> onNext()
                    totalDrag >= thresholdPx -> onPrevious()
                }
                totalDrag = 0f
            },
            onDragCancel = { totalDrag = 0f }
        )
    }
}


@Composable
fun PeriodSelector(
    label: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onJumpToDate: (Long) -> Unit,
    startMillis: Long,
    onJumpToPresent: () -> Unit,
    isCurrent: Boolean
)
{
    val cal = Calendar.getInstance().apply { timeInMillis = startMillis }
    val context = LocalContext.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ){

            Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically

        ) {
            IconButton(onClick = onPrevious) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Previous month")
            }
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable {
                    DatePickerDialog(
                        context,
                        { _, year, month, dayOfMonth ->
                            cal.set(year, month, dayOfMonth, 0, 0, 0)
                            cal.set(Calendar.MILLISECOND, 0)
                            onJumpToDate(cal.timeInMillis)
                        },
                        cal.get(Calendar.YEAR),            // add this line
                        cal.get(Calendar.MONTH),           // add this line
                        cal.get(Calendar.DAY_OF_MONTH)
                    ).show()
                }
            )
            IconButton(onClick = onNext) {
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = "Next month")
            }
        }
        Button(
            onClick = onJumpToPresent,
            enabled = !isCurrent,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFFDE6812),
                contentColor = Color.White,
                disabledContainerColor = Color(0xFF455A64),
                disabledContentColor = Color.White.copy(alpha = 0.7f)
            ),
        ) {
            Text(if (isCurrent) "Current period" else "Jump to present")
        }
    }
}