package com.reverse.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.reverse.app.data.model.ApkAnalysis
import com.reverse.app.data.model.AppDetail
import com.reverse.app.data.model.DexClassInfo
import com.reverse.app.data.model.InstalledApp
import com.reverse.app.data.model.ManifestInfo
import com.reverse.app.data.parser.ApkParser
import com.reverse.app.data.parser.DexParser
import com.reverse.app.data.parser.ManifestParser
import com.reverse.app.data.repository.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppUiState(
    val installedApps: List<InstalledApp> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val searchQuery: String = "",
    val selectedAppDetail: AppDetail? = null,
    val apkAnalysis: ApkAnalysis? = null,
    val manifestInfo: ManifestInfo? = null,
    val dexClasses: List<DexClassInfo> = emptyList(),
    val dexStrings: List<String> = emptyList(),
    val isAnalyzing: Boolean = false,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AppRepository(application.packageManager)

    private val _uiState = MutableStateFlow(AppUiState())
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    init {
        loadInstalledApps()
    }

    fun loadInstalledApps() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val apps = withContext(Dispatchers.IO) {
                    repository.getInstalledApps()
                }
                _uiState.value = _uiState.value.copy(
                    installedApps = apps,
                    isLoading = false,
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = "Failed to load apps: ${e.message}",
                )
            }
        }
    }

    fun searchApps(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
    }

    fun loadAppDetail(packageName: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            try {
                val detail = withContext(Dispatchers.IO) {
                    repository.getAppDetail(packageName)
                }
                _uiState.value = _uiState.value.copy(
                    selectedAppDetail = detail,
                    isLoading = false,
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = "Failed to load app details: ${e.message}",
                )
            }
        }
    }

    fun analyzeApk(filePath: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isAnalyzing = true, error = null)
            try {
                val analysis = withContext(Dispatchers.IO) {
                    ApkParser.analyze(filePath).getOrThrow()
                }
                val manifest = withContext(Dispatchers.IO) {
                    analysis.manifestXml?.let { xml ->
                        runCatching {
                            val zip = java.util.zip.ZipFile(java.io.File(filePath))
                            val bytes = zip.getEntry("AndroidManifest.xml")?.let {
                                zip.getInputStream(it).readBytes()
                            }
                            zip.close()
                            bytes
                        }.getOrNull()?.let { ManifestParser.parse(it).getOrNull() }
                    }
                }
                val dexStrings = withContext(Dispatchers.IO) {
                    runCatching { DexParser.extractStrings(filePath).getOrDefault(emptyList()) }
                        .getOrDefault(emptyList())
                }

                _uiState.value = _uiState.value.copy(
                    apkAnalysis = analysis,
                    manifestInfo = manifest,
                    dexStrings = dexStrings,
                    isAnalyzing = false,
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isAnalyzing = false,
                    error = "Analysis failed: ${e.message}",
                )
            }
        }
    }

    fun loadDexClasses(apkPath: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                val classes = withContext(Dispatchers.IO) {
                    DexParser.getSimpleClassList(apkPath).getOrDefault(emptyList())
                }
                _uiState.value = _uiState.value.copy(
                    dexClasses = classes.map { DexClassInfo(it, emptyList(), emptyList()) },
                    isLoading = false,
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = "Failed to load DEX classes: ${e.message}",
                )
            }
        }
    }

    fun updateError(message: String) {
        _uiState.value = _uiState.value.copy(
            error = message,
            isAnalyzing = false,
        )
    }

    fun clearAnalysis() {
        _uiState.value = _uiState.value.copy(
            apkAnalysis = null,
            manifestInfo = null,
            dexClasses = emptyList(),
            dexStrings = emptyList(),
            selectedAppDetail = null,
            error = null,
        )
    }
}
