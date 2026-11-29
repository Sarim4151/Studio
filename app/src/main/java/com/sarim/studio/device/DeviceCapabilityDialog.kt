package com.sarim.studio.device

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DeviceCapabilityDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<DeviceCapabilityReport?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(true) }
    var benchmarking by remember { mutableStateOf(false) }
    var benchmark by remember { mutableStateOf<WorkloadBenchmarkResult?>(null) }

    fun refresh() {
        scope.launch {
            scanning = true
            error = null
            try {
                report = withContext(Dispatchers.IO) { DeviceCapabilityProfiler.inspect(context) }
                benchmark = DeviceCapabilityProfiler.loadBenchmark(context)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                error = failure.message ?: "Device capability scan failed"
            } finally {
                scanning = false
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Device & rendering profile") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (scanning && report == null) {
                    CircularProgressIndicator()
                    Text("Inspecting hardware, memory, display, thermal state and media codecs…")
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                report?.let { data ->
                    Text("${data.manufacturer} ${data.model}", style = MaterialTheme.typography.titleMedium)
                    Text("Android ${data.androidVersion} (API ${data.sdkInt}) · ${data.cpuCores} available CPU cores")
                    Text("ABIs: ${data.abis.joinToString()}")
                    Text("Memory: ${formatBytes(data.memoryAvailableBytes)} available / ${formatBytes(data.memoryTotalBytes)} total")
                    Text("App heap limit: ${formatBytes(data.appHeapMaxBytes)}")
                    Text("Free storage: ${formatBytes(data.storageAvailableBytes)}")
                    Text("Display: ${data.displayWidthPx ?: "?"} × ${data.displayHeightPx ?: "?"} · ${data.refreshRatesHz.joinToString { "%.0f".format(it) } } Hz")
                    Text("OpenGL ES: ${data.glEsVersion ?: "not reported"}")
                    Text("Battery temperature: ${data.batteryTemperatureC?.let { "%.1f°C".format(it) } ?: "not reported"}")
                    Text("Android thermal status: ${data.thermalStatus}")
                    data.thermalHeadroom?.let { Text("Thermal headroom (10s): %.2f".format(it)) }
                    Spacer(Modifier.height(4.dp))
                    Text("Adaptive starting profile", style = MaterialTheme.typography.titleSmall)
                    Text("${data.renderPolicy.tier}: ${data.renderPolicy.previewLongEdgePx}px preview, ${data.renderPolicy.previewFrameRate} FPS, recommended decoder concurrency ${data.renderPolicy.maxConcurrentVideoDecoders}, ${data.renderPolicy.recommendedSegmentMinutes}-minute segments.")
                    Text(data.renderPolicy.reason, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Text("Studio workload benchmark", style = MaterialTheme.typography.titleSmall)
                    benchmark?.let { result ->
                        Text("Procedural renderer (software Canvas): %.1f FPS · YUV conversion: %.1f FPS".format(result.canvasFramesPerSecond, result.yuvFramesPerSecond))
                        Text("H.264 encoder: ${result.encoderFramesPerSecond?.let { "%.1f FPS".format(it) } ?: "unavailable"} · ${result.encoderName ?: "no encoder"}")
                        Text("Video decoder: ${result.decoderFramesPerSecond?.let { "%.1f FPS".format(it) } ?: "unavailable"} (MediaMetadataRetriever)")
                        Text("Last run: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(result.completedAtEpochMs))}")
                        if (result.thermalStop) Text("Last benchmark stopped because the device reached severe thermal status.", color = MaterialTheme.colorScheme.error)
                    } ?: Text("No workload benchmark has been run yet.")
                    Button(
                        enabled = !benchmarking && !scanning,
                        onClick = {
                            scope.launch {
                                benchmarking = true
                                error = null
                                try {
                                    benchmark = StudioWorkloadBenchmark.run(context)
                                    report = withContext(Dispatchers.IO) { DeviceCapabilityProfiler.inspect(context) }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Throwable) {
                                    error = failure.message ?: "Workload benchmark failed"
                                } finally {
                                    benchmarking = false
                                }
                            }
                        },
                    ) { Text(if (benchmarking) "Benchmarking…" else "Run workload benchmark") }
                    Spacer(Modifier.height(4.dp))
                    Text("Supported video codecs", style = MaterialTheme.typography.titleSmall)
                    if (data.codecs.isEmpty()) Text("No matching codec capabilities were reported.")
                    data.codecs.forEach { codec ->
                        Text(
                            "${codec.mimeType} · ${if (codec.encoder) "encoder" else "decoder"} · " +
                                "${when (codec.hardwareAccelerated) { true -> "hardware" ; false -> "software" ; null -> "unknown" }} · " +
                                "${codec.maxWidth ?: "?"} × ${codec.maxHeight ?: "?"}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text("Codec limits are Android-reported capability ranges, not a guarantee that every size/rate combination works.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { refresh() }, enabled = !scanning && !benchmarking) { Text("Rescan") }
                        Button(onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Studio device capability report")
                                putExtra(Intent.EXTRA_TEXT, data.toReportText() + "\n\n" + (benchmark?.toReportText() ?: "No Studio workload benchmark recorded."))
                            }
                            context.startActivity(Intent.createChooser(share, "Share device report"))
                        }) { Text("Share report") }
                    }
                }
                if (scanning && report != null) Text("Refreshing device information…")
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Close") } },
    )
}

private fun formatBytes(value: Long): String {
    val mib = value.toDouble() / (1024.0 * 1024.0)
    return if (mib >= 1024.0) "%.2f GB".format(mib / 1024.0) else "%.0f MB".format(mib)
}

private fun DeviceCapabilityReport.toReportText(): String = buildString {
    appendLine("Studio Device Capability Report")
    appendLine("$manufacturer $model")
    appendLine("Android $androidVersion (API $sdkInt)")
    appendLine("ABIs: ${abis.joinToString()}")
    appendLine("CPU cores: $cpuCores")
    appendLine("RAM: ${formatBytes(memoryAvailableBytes)} available / ${formatBytes(memoryTotalBytes)} total")
    appendLine("App heap max: ${formatBytes(appHeapMaxBytes)}")
    appendLine("Free storage: ${formatBytes(storageAvailableBytes)}")
    appendLine("Display: ${displayWidthPx ?: "?"} × ${displayHeightPx ?: "?"}")
    appendLine("Refresh rates: ${refreshRatesHz.joinToString()}")
    appendLine("OpenGL ES: ${glEsVersion ?: "unknown"}")
    appendLine("Battery temperature: ${batteryTemperatureC ?: "unknown"}")
    appendLine("Thermal status: $thermalStatus; headroom: ${thermalHeadroom ?: "unknown"}")
    appendLine("Adaptive profile: ${renderPolicy.tier}")
    appendLine("Preview: ${renderPolicy.previewLongEdgePx}px / ${renderPolicy.previewFrameRate} FPS")
    appendLine("Recommended decoder concurrency: ${renderPolicy.maxConcurrentVideoDecoders}")
    appendLine("Segment recommendation: ${renderPolicy.recommendedSegmentMinutes} minutes")
    appendLine("Codecs:")
    codecs.forEach {
        appendLine("- ${it.mimeType} ${if (it.encoder) "encoder" else "decoder"} ${it.name}; hardware=${it.hardwareAccelerated}; max=${it.maxWidth}x${it.maxHeight}")
    }
}
