package ru.school.timetable.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.school.timetable.R
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.domain.qr.QrBitmapGenerator
import ru.school.timetable.domain.qr.QrScheduleCodec

/**
 * Диалог «Поделиться QR-кодом»: показывает крупный чёрно-белый QR активной
 * смены активного профиля на принудительно белой подложке, чтобы код оставался
 * читаемым в тёмной и AMOLED-теме. Генерация идёт в фоне и не блокирует UI.
 */
@Composable
fun QrShareDialog(
    timetable: Timetable,
    onDismiss: () -> Unit,
) {
    val payloadResult = remember(timetable) {
        runCatching { QrScheduleCodec.encode(timetable) }
    }
    val bitmapResult by produceState<Result<Bitmap>?>(initialValue = null, payloadResult) {
        value = payloadResult.mapCatching { payload ->
            withContext(Dispatchers.Default) {
                QrBitmapGenerator.generate(payload, QR_BITMAP_SIZE_PX)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.qr_share_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.qr_share_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                val result = bitmapResult
                when {
                    result == null -> Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }

                    result.isSuccess -> {
                        val bitmap = result.getOrThrow()
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .background(Color.White, RoundedCornerShape(12.dp))
                                .padding(8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = stringResource(R.string.qr_share_description),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f),
                            )
                        }
                    }

                    else -> Text(
                        text = stringResource(R.string.qr_share_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.qr_close))
            }
        },
    )
}

private const val QR_BITMAP_SIZE_PX = 1024
