package org.avitrack.app.data.export

import androidx.compose.runtime.Composable

actual object CsvFileSaver {
    @Composable
    actual fun rememberSave(
        onResult: (CsvExportResult) -> Unit,
    ): (fileName: String, content: String) -> Unit = { _, _ ->
        onResult(CsvExportResult.Failed)
    }
}
