package com.smartfilemaster.pro.ui.components

import androidx.compose.ui.graphics.Color
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.StorageRoot
import java.util.Locale

enum class FolderVisualKind {
    STANDARD,
    OPEN,
    EMPTY,
    PARENT,
    HIDDEN,
    LOCKED,
    FAVORITE,
    DOWNLOADS,
    DOCUMENTS,
    PICTURES,
    CAMERA,
    MUSIC,
    VIDEOS,
    ARCHIVES,
    ANDROID,
    RECENT,
}

enum class StorageRootVisualKind {
    INTERNAL_STORAGE,
    SD_CARD,
    USB_STORAGE,
    APP_PRIVATE,
}

enum class SpecialSectionKind {
    INSTALLED_APPS,
    RECYCLE_BIN,
    APP_PRIVATE_STORAGE,
}

enum class FileIconShape {
    FOLDED_PAGE,
    ROUNDED_CARD,
    ARCHIVE_ZIP,
    ARCHIVE_RAR,
    ARCHIVE_BOX,
    ARCHIVE_7Z,
    ARCHIVE_GZ,
    DATABASE_STACK,
    APK_BADGE,
}

enum class FileIconGlyph {
    NONE,
    TEXT_LINES,
    CODE_TAGS,
    BRACES,
    MARKDOWN_ARROW,
    LETTER_W,
    LETTER_X,
    LETTER_P,
    PDF_RIBBON,
    TABLE_GRID,
    PIE_CHART,
    BOOK,
    PHOTO_LANDSCAPE,
    SVG_BEZIER,
    AUDIO_NOTE,
    AUDIO_WAVE,
    AUDIO_EQ,
    VIDEO_PLAY_CIRCLE,
    VIDEO_CLAPPER,
    VIDEO_PLAY_BOX,
    FONT_AA,
    DISC_ISO,
    BINARY_BITS,
    WINDOWS_GRID,
    GEAR,
    LOG_LIST,
    SHORTCUT_ARROW,
    CYLINDER_SQL,
    BACKUP_UNDO,
    TEMP_CLOCK,
    QUESTION_MARK,
    PS_MARK,
    AI_MARK,
    ANDROID_ROBOT,
    TERMINAL_PROMPT,
}

data class FileIconSpec(
    val shape: FileIconShape,
    val glyph: FileIconGlyph,
    val topColor: Color,
    val bottomColor: Color,
    val foldColor: Color = Color(0x33000000),
    val badgeLabel: String = "",
    val badgeColor: Color = Color(0x30000000),
    val foregroundColor: Color = Color.White,
    val accentColor: Color = Color.White,
    val isLightSurface: Boolean = false,
    val glyphPanelColor: Color? = null,
)

object FileIconCatalog {

    // Pre-allocated rich gradient specs to avoid allocations during LazyColumn scrolling
    private val SPEC_TXT = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.TEXT_LINES,
        topColor = Color(0xFFF8FAFC),
        bottomColor = Color(0xFFCBD5E1),
        foldColor = Color(0xFF94A3B8),
        badgeLabel = "TXT",
        badgeColor = Color(0xFF475569),
        foregroundColor = Color(0xFF334155),
        accentColor = Color(0xFF475569),
        isLightSurface = true,
    )

    private val SPEC_MD = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.MARKDOWN_ARROW,
        topColor = Color(0xFF4ADE80),
        bottomColor = Color(0xFF15803D),
        foldColor = Color(0xFF166534),
        badgeLabel = "MD",
        badgeColor = Color(0x38052E16),
        foregroundColor = Color.White,
    )

    private val SPEC_RTF = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.TEXT_LINES,
        topColor = Color(0xFF3B82F6),
        bottomColor = Color(0xFF1E40AF),
        foldColor = Color(0xFF1E3A8A),
        badgeLabel = "RTF",
        badgeColor = Color(0x380F172A),
        foregroundColor = Color.White,
    )

    private fun docSpec(label: String) = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.LETTER_W,
        topColor = Color(0xFF60A5FA),
        bottomColor = Color(0xFF1D4ED8),
        foldColor = Color(0xFF1E3A8A),
        badgeLabel = label,
        badgeColor = Color(0x400F172A),
        foregroundColor = Color.White,
    )

    private val SPEC_DOC = docSpec("DOC")
    private val SPEC_DOCX = docSpec("DOCX").copy(
        isLightSurface = true,
        glyphPanelColor = Color(0xFFF1F5F9),
        foregroundColor = Color(0xFF1744AB),
    )
    private val SPEC_ODT = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.TEXT_LINES,
        topColor = Color(0xFF818CF8),
        bottomColor = Color(0xFF4338CA),
        foldColor = Color(0xFF312E81),
        badgeLabel = "ODT",
        badgeColor = Color(0x381E1B4B),
    )

    private fun xlsSpec(label: String, glyph: FileIconGlyph = FileIconGlyph.LETTER_X) = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = glyph,
        topColor = Color(0xFF4ADE80),
        bottomColor = Color(0xFF15803D),
        foldColor = Color(0xFF14532D),
        badgeLabel = label,
        badgeColor = Color(0x40052E16),
    )

    private val SPEC_XLS = xlsSpec("XLS", FileIconGlyph.TABLE_GRID)
    private val SPEC_XLSX = xlsSpec("XLSX", FileIconGlyph.LETTER_X).copy(
        isLightSurface = true,
        glyphPanelColor = Color(0xFFF1F5F9),
        foregroundColor = Color(0xFF166534),
    )
    private val SPEC_XLSM = xlsSpec("XLSM", FileIconGlyph.LETTER_X)
    private val SPEC_XLSB = xlsSpec("XLSB", FileIconGlyph.TABLE_GRID)
    private val SPEC_ODS = xlsSpec("ODS", FileIconGlyph.TABLE_GRID)
    private val SPEC_CSV = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.TABLE_GRID,
        topColor = Color(0xFFEF4444),
        bottomColor = Color(0xFF991B1B),
        foldColor = Color(0xFF7F1D1D),
        badgeLabel = "CSV",
        badgeColor = Color(0x40450A0A),
    )
    private val SPEC_TSV = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.TABLE_GRID,
        topColor = Color(0xFFF472B6),
        bottomColor = Color(0xFFBE185D),
        foldColor = Color(0xFF831843),
        badgeLabel = "TSV",
        badgeColor = Color(0x40500724),
    )

    private fun pptSpec(label: String, glyph: FileIconGlyph) = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = glyph,
        topColor = Color(0xFFFB923C),
        bottomColor = Color(0xFFC2410C),
        foldColor = Color(0xFF9A3412),
        badgeLabel = label,
        badgeColor = Color(0x40431407),
    )

    private val SPEC_PPT = pptSpec("PPT", FileIconGlyph.PIE_CHART)
    private val SPEC_PPTX = pptSpec("PPTX", FileIconGlyph.LETTER_P).copy(
        isLightSurface = true,
        glyphPanelColor = Color(0xFFF1F5F9),
        foregroundColor = Color(0xFF9A3412),
    )
    private val SPEC_ODP = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.PIE_CHART,
        topColor = Color(0xFFFBBF24),
        bottomColor = Color(0xFFD97706),
        foldColor = Color(0xFF92400E),
        badgeLabel = "ODP",
        badgeColor = Color(0x40451A03),
    )

    private val SPEC_PDF = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.PDF_RIBBON,
        topColor = Color(0xFFF87171),
        bottomColor = Color(0xFFB91C1C),
        foldColor = Color(0xFF7F1D1D),
        badgeLabel = "PDF",
        badgeColor = Color(0x40450A0A),
    )

    private fun ebookSpec(label: String) = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.BOOK,
        topColor = Color(0xFF2DD4BF),
        bottomColor = Color(0xFF0F766E),
        foldColor = Color(0xFF115E59),
        badgeLabel = label,
        badgeColor = Color(0x40042F2E),
    )

    private val SPEC_EPUB = ebookSpec("EPUB")

    private val SPEC_PSD = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.PS_MARK,
        topColor = Color(0xFF1E3A8A),
        bottomColor = Color(0xFF0F172A),
        foldColor = Color(0xFF9EDCFB),
        badgeLabel = "PSD",
        badgeColor = Color(0xFF0284C7),
        foregroundColor = Color(0xFF38BDF8),
        accentColor = Color(0xFF38BDF8),
    )

    private val SPEC_AI = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.AI_MARK,
        topColor = Color(0xFF7C2D12),
        bottomColor = Color(0xFF271104),
        foldColor = Color(0xFFFDBA74),
        badgeLabel = "AI",
        badgeColor = Color(0xFFEA580C),
        foregroundColor = Color(0xFFFB923C),
        accentColor = Color(0xFFFB923C),
    )

    // Archives
    private val SPEC_ZIP = FileIconSpec(
        shape = FileIconShape.ARCHIVE_ZIP,
        glyph = FileIconGlyph.NONE,
        topColor = Color(0xFFA855F7),
        bottomColor = Color(0xFF6D28D9),
        badgeLabel = "ZIP",
        badgeColor = Color(0xFF4C1D95),
    )
    private fun rarSpec(label: String) = FileIconSpec(
        shape = FileIconShape.ARCHIVE_RAR,
        glyph = FileIconGlyph.NONE,
        topColor = Color(0xFFF59E0B),
        bottomColor = Color(0xFF4F46E5),
        badgeLabel = label,
        badgeColor = Color(0xFF1E1B4B),
    )
    private val SPEC_RAR = rarSpec("RAR")
    private val SPEC_RAR5 = rarSpec("RAR5")
    private val SPEC_7Z = FileIconSpec(
        shape = FileIconShape.ARCHIVE_7Z,
        glyph = FileIconGlyph.NONE,
        topColor = Color(0xFF64748B),
        bottomColor = Color(0xFF1E293B),
        badgeLabel = "7Z",
        badgeColor = Color(0xFF0F172A),
    )
    private val SPEC_TAR = FileIconSpec(
        shape = FileIconShape.ARCHIVE_BOX,
        glyph = FileIconGlyph.NONE,
        topColor = Color(0xFFFBBF24),
        bottomColor = Color(0xFFB45309),
        badgeLabel = "TAR",
        badgeColor = Color(0xFF78350F),
    )
    private fun gzSpec(label: String) = FileIconSpec(
        shape = FileIconShape.ARCHIVE_GZ,
        glyph = FileIconGlyph.NONE,
        topColor = Color(0xFFFCD34D),
        bottomColor = Color(0xFFD97706),
        badgeLabel = label,
        badgeColor = Color(0xFF78350F),
    )
    private val SPEC_GZ = gzSpec("GZ")
    private val SPEC_TGZ = gzSpec("TGZ")
    private val SPEC_BZ2 = FileIconSpec(
        shape = FileIconShape.ARCHIVE_BOX,
        glyph = FileIconGlyph.NONE,
        topColor = Color(0xFFFB923C),
        bottomColor = Color(0xFF9A3412),
        badgeLabel = "BZ2",
        badgeColor = Color(0xFF7C2D12),
    )
    private val SPEC_XZ = FileIconSpec(
        shape = FileIconShape.ARCHIVE_BOX,
        glyph = FileIconGlyph.NONE,
        topColor = Color(0xFF38BDF8),
        bottomColor = Color(0xFF0369A1),
        badgeLabel = "XZ",
        badgeColor = Color(0xFF0C4A6E),
    )

    // Images (fallbacks & vector/raw formats)
    private fun photoSpec(label: String, top: Color = Color(0xFF38BDF8), bottom: Color = Color(0xFF0284C7)) = FileIconSpec(
        shape = FileIconShape.ROUNDED_CARD,
        glyph = FileIconGlyph.PHOTO_LANDSCAPE,
        topColor = top,
        bottomColor = bottom,
        badgeLabel = label,
        badgeColor = Color(0x550F172A),
    )
    private val SPEC_SVG = FileIconSpec(
        shape = FileIconShape.ROUNDED_CARD,
        glyph = FileIconGlyph.SVG_BEZIER,
        topColor = Color(0xFF2DD4BF),
        bottomColor = Color(0xFF0E7490),
        badgeLabel = "SVG",
        badgeColor = Color(0x55083344),
    )

    // Audio
    private fun audioSpec(label: String, glyph: FileIconGlyph, top: Color, bottom: Color) = FileIconSpec(
        shape = FileIconShape.ROUNDED_CARD,
        glyph = glyph,
        topColor = top,
        bottomColor = bottom,
        badgeLabel = label,
        badgeColor = Color(0x450F172A),
    )
    private val SPEC_MP3 = audioSpec("MP3", FileIconGlyph.AUDIO_NOTE, Color(0xFFF472B6), Color(0xFFBE185D))
    private val SPEC_WAV = audioSpec("WAV", FileIconGlyph.AUDIO_WAVE, Color(0xFF818CF8), Color(0xFF4338CA))
    private val SPEC_FLAC = audioSpec("FLAC", FileIconGlyph.AUDIO_EQ, Color(0xFF60A5FA), Color(0xFF1D4ED8))
    private val SPEC_AAC = audioSpec("AAC", FileIconGlyph.AUDIO_WAVE, Color(0xFFC084FC), Color(0xFF7E22CE))
    private val SPEC_M4A = audioSpec("M4A", FileIconGlyph.AUDIO_NOTE, Color(0xFFFB7185), Color(0xFFE11D48))
    private val SPEC_OGG = audioSpec("OGG", FileIconGlyph.AUDIO_WAVE, Color(0xFF38BDF8), Color(0xFF0369A1))
    private val SPEC_OPUS = audioSpec("OPUS", FileIconGlyph.AUDIO_EQ, Color(0xFFA78BFA), Color(0xFF5B21B6))
    private val SPEC_WMA = audioSpec("WMA", FileIconGlyph.AUDIO_NOTE, Color(0xFFFB923C), Color(0xFFC2410C))

    // Video
    private fun videoSpec(label: String, glyph: FileIconGlyph, top: Color, bottom: Color) = FileIconSpec(
        shape = FileIconShape.ROUNDED_CARD,
        glyph = glyph,
        topColor = top,
        bottomColor = bottom,
        badgeLabel = label,
        badgeColor = Color(0x550F172A),
    )
    private val SPEC_MP4 = videoSpec("MP4", FileIconGlyph.VIDEO_PLAY_CIRCLE, Color(0xFFD946EF), Color(0xFF7E22CE))
    private val SPEC_MKV = videoSpec("MKV", FileIconGlyph.VIDEO_CLAPPER, Color(0xFF8B5CF6), Color(0xFF4C1D95))
    private val SPEC_AVI = videoSpec("AVI", FileIconGlyph.VIDEO_PLAY_BOX, Color(0xFF60A5FA), Color(0xFF1D4ED8))
    private val SPEC_MOV = videoSpec("MOV", FileIconGlyph.VIDEO_PLAY_CIRCLE, Color(0xFF38BDF8), Color(0xFF1E40AF))
    private val SPEC_WEBM = videoSpec("WEBM", FileIconGlyph.VIDEO_PLAY_BOX, Color(0xFF6366F1), Color(0xFF312E81))

    // APK & Split bundles
    private val SPEC_APK = FileIconSpec(
        shape = FileIconShape.APK_BADGE,
        glyph = FileIconGlyph.ANDROID_ROBOT,
        topColor = Color(0xFFA3E635),
        bottomColor = Color(0xFF16A34A),
        badgeLabel = "APK",
        badgeColor = Color(0xFF14532D),
    )
    private fun splitApkSpec(label: String) = FileIconSpec(
        shape = FileIconShape.APK_BADGE,
        glyph = FileIconGlyph.ANDROID_ROBOT,
        topColor = Color(0xFF4ADE80),
        bottomColor = Color(0xFF0D9488),
        badgeLabel = label,
        badgeColor = Color(0xFF115E59),
        accentColor = Color(0xFFDCFCE7),
    )

    // Code & Config
    private val SPEC_HTML = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.CODE_TAGS,
        topColor = Color(0xFF38BDF8),
        bottomColor = Color(0xFF0284C7),
        foldColor = Color(0xFF0369A1),
        badgeLabel = "HTML",
        badgeColor = Color(0x40082F49),
    )
    private val SPEC_XML = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.CODE_TAGS,
        topColor = Color(0xFFFB923C),
        bottomColor = Color(0xFFEA580C),
        foldColor = Color(0xFF9A3412),
        badgeLabel = "XML",
        badgeColor = Color(0x40431407),
    )
    private val SPEC_JSON = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.BRACES,
        topColor = Color(0xFFC084FC),
        bottomColor = Color(0xFF7E22CE),
        foldColor = Color(0xFF581C87),
        badgeLabel = "JSON",
        badgeColor = Color(0x403B0764),
    )
    private fun silverCodeSpec(label: String, glyph: FileIconGlyph = FileIconGlyph.CODE_TAGS) = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = glyph,
        topColor = Color(0xFFF1F5F9),
        bottomColor = Color(0xFFCBD5E1),
        foldColor = Color(0xFF94A3B8),
        badgeLabel = label,
        badgeColor = Color(0xFF1E3A8A),
        foregroundColor = Color(0xFF1E3A8A),
        accentColor = Color(0xFF334155),
        isLightSurface = true,
    )
    private fun coloredCodeSpec(
        label: String,
        top: Color,
        bottom: Color,
        fold: Color,
        glyph: FileIconGlyph = FileIconGlyph.CODE_TAGS,
        light: Boolean = false,
    ) = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = glyph,
        topColor = top,
        bottomColor = bottom,
        foldColor = fold,
        badgeLabel = label,
        badgeColor = if (light) Color(0xFF1E293B) else Color(0x440F172A),
        foregroundColor = if (light) Color(0xFF1E293B) else Color.White,
        isLightSurface = light,
    )

    private val SPEC_SQL = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.CYLINDER_SQL,
        topColor = Color(0xFFA855F7),
        bottomColor = Color(0xFF6B21A8),
        foldColor = Color(0xFF581C87),
        badgeLabel = "SQL",
        badgeColor = Color(0x403B0764),
    )
    private val SPEC_LOG = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.LOG_LIST,
        topColor = Color(0xFFC084FC),
        bottomColor = Color(0xFF7E22CE),
        foldColor = Color(0xFF581C87),
        badgeLabel = "LOG",
        badgeColor = Color(0x403B0764),
    )
    private fun configSpec(label: String) = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.GEAR,
        topColor = Color(0xFFF1F5F9),
        bottomColor = Color(0xFFCBD5E1),
        foldColor = Color(0xFF94A3B8),
        badgeLabel = label,
        badgeColor = Color(0xFF334155),
        foregroundColor = Color(0xFF334155),
        isLightSurface = true,
    )

    // System & Misc
    private fun diskSpec(label: String) = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.DISC_ISO,
        topColor = Color(0xFF64748B),
        bottomColor = Color(0xFF1E293B),
        foldColor = Color(0xFF0F172A),
        badgeLabel = label,
        badgeColor = Color(0x55020617),
    )
    private fun binarySpec(label: String) = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.BINARY_BITS,
        topColor = Color(0xFF3B82F6),
        bottomColor = Color(0xFF1E3A8A),
        foldColor = Color(0xFF172554),
        badgeLabel = label,
        badgeColor = Color(0x450F172A),
    )
    private fun windowsExeSpec(label: String) = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.WINDOWS_GRID,
        topColor = Color(0xFFF8FAFC),
        bottomColor = Color(0xFFCBD5E1),
        foldColor = Color(0xFF94A3B8),
        badgeLabel = label,
        badgeColor = Color(0xFF0284C7),
        foregroundColor = Color(0xFF0284C7),
        isLightSurface = true,
    )
    private fun libSpec(label: String) = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.GEAR,
        topColor = Color(0xFFF8FAFC),
        bottomColor = Color(0xFFCBD5E1),
        foldColor = Color(0xFF94A3B8),
        badgeLabel = label,
        badgeColor = Color(0xFF1E3A8A),
        foregroundColor = Color(0xFF1E3A8A),
        isLightSurface = true,
    )
    private fun dbSpec(label: String) = FileIconSpec(
        shape = FileIconShape.DATABASE_STACK,
        glyph = FileIconGlyph.NONE,
        topColor = Color(0xFF475569),
        bottomColor = Color(0xFF0F172A),
        badgeLabel = label,
        badgeColor = Color(0xFF020617),
    )
    private fun fontSpec(label: String) = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.FONT_AA,
        topColor = Color(0xFF818CF8),
        bottomColor = Color(0xFF4338CA),
        foldColor = Color(0xFF312E81),
        badgeLabel = label,
        badgeColor = Color(0x401E1B4B),
    )
    private fun shortcutSpec(label: String) = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.SHORTCUT_ARROW,
        topColor = Color(0xFFF8FAFC),
        bottomColor = Color(0xFFCBD5E1),
        foldColor = Color(0xFF94A3B8),
        badgeLabel = label,
        badgeColor = Color(0xFF1D4ED8),
        foregroundColor = Color(0xFF1D4ED8),
        isLightSurface = true,
    )
    private val SPEC_BACKUP = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.BACKUP_UNDO,
        topColor = Color(0xFFFCD34D),
        bottomColor = Color(0xFFD97706),
        foldColor = Color(0xFF92400E),
        badgeLabel = "BAK",
        badgeColor = Color(0x45451A03),
    )
    private val SPEC_TEMP = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.TEMP_CLOCK,
        topColor = Color(0xFFE2E8F0),
        bottomColor = Color(0xFF94A3B8),
        foldColor = Color(0xFF64748B),
        badgeLabel = "TMP",
        badgeColor = Color(0xFF475569),
        foregroundColor = Color(0xFF334155),
        isLightSurface = true,
    )
    private val SPEC_UNKNOWN = FileIconSpec(
        shape = FileIconShape.FOLDED_PAGE,
        glyph = FileIconGlyph.QUESTION_MARK,
        topColor = Color(0xFFF8FAFC),
        bottomColor = Color(0xFFCBD5E1),
        foldColor = Color(0xFF94A3B8),
        badgeLabel = "",
        foregroundColor = Color(0xFF475569),
        isLightSurface = true,
    )

    private val EXTENSION_SPECS: Map<String, FileIconSpec> = hashMapOf(
        // Documents
        "txt" to SPEC_TXT,
        "md" to SPEC_MD,
        "markdown" to SPEC_MD,
        "rtf" to SPEC_RTF,
        "doc" to SPEC_DOC,
        "dot" to SPEC_DOC,
        "docx" to SPEC_DOCX,
        "dotx" to SPEC_DOCX,
        "pages" to SPEC_DOCX,
        "wpd" to SPEC_DOC,
        "odt" to SPEC_ODT,
        "xls" to SPEC_XLS,
        "xlsx" to SPEC_XLSX,
        "xlsm" to SPEC_XLSM,
        "xlsb" to SPEC_XLSB,
        "numbers" to SPEC_XLSX,
        "ods" to SPEC_ODS,
        "csv" to SPEC_CSV,
        "tsv" to SPEC_TSV,
        "ppt" to SPEC_PPT,
        "pps" to SPEC_PPT,
        "pptx" to SPEC_PPTX,
        "ppsx" to SPEC_PPTX,
        "key" to SPEC_PPTX,
        "odp" to SPEC_ODP,
        "pdf" to SPEC_PDF,
        "epub" to SPEC_EPUB,
        "mobi" to ebookSpec("MOBI"),
        "azw" to ebookSpec("AZW"),
        "azw3" to ebookSpec("AZW3"),
        "fb2" to ebookSpec("FB2"),
        "psd" to SPEC_PSD,
        "psb" to SPEC_PSD,
        "ai" to SPEC_AI,
        "eps" to SPEC_AI,

        // Archives
        "zip" to SPEC_ZIP,
        "rar" to SPEC_RAR,
        "rar5" to SPEC_RAR5,
        "7z" to SPEC_7Z,
        "tar" to SPEC_TAR,
        "gz" to SPEC_GZ,
        "tgz" to SPEC_TGZ,
        "tar.gz" to SPEC_TGZ,
        "bz2" to SPEC_BZ2,
        "tbz2" to SPEC_BZ2,
        "tar.bz2" to SPEC_BZ2,
        "xz" to SPEC_XZ,
        "txz" to SPEC_XZ,
        "tar.xz" to SPEC_XZ,
        "zst" to FileIconSpec(FileIconShape.ARCHIVE_BOX, FileIconGlyph.NONE, Color(0xFF2DD4BF), Color(0xFF0F766E), badgeLabel = "ZST", badgeColor = Color(0xFF134E4A)),
        "tzst" to FileIconSpec(FileIconShape.ARCHIVE_BOX, FileIconGlyph.NONE, Color(0xFF2DD4BF), Color(0xFF0F766E), badgeLabel = "TZST", badgeColor = Color(0xFF134E4A)),
        "tar.zst" to FileIconSpec(FileIconShape.ARCHIVE_BOX, FileIconGlyph.NONE, Color(0xFF2DD4BF), Color(0xFF0F766E), badgeLabel = "TZST", badgeColor = Color(0xFF134E4A)),
        "lz4" to FileIconSpec(FileIconShape.ARCHIVE_BOX, FileIconGlyph.NONE, Color(0xFF60A5FA), Color(0xFF1E40AF), badgeLabel = "LZ4", badgeColor = Color(0xFF1E3A8A)),
        "tar.lz4" to FileIconSpec(FileIconShape.ARCHIVE_BOX, FileIconGlyph.NONE, Color(0xFF60A5FA), Color(0xFF1E40AF), badgeLabel = "LZ4", badgeColor = Color(0xFF1E3A8A)),
        "tar.lz" to FileIconSpec(FileIconShape.ARCHIVE_BOX, FileIconGlyph.NONE, Color(0xFF60A5FA), Color(0xFF1E40AF), badgeLabel = "TLZ", badgeColor = Color(0xFF1E3A8A)),
        "tar.z" to SPEC_GZ,
        "cab" to FileIconSpec(FileIconShape.ARCHIVE_BOX, FileIconGlyph.NONE, Color(0xFFA78BFA), Color(0xFF5B21B6), badgeLabel = "CAB", badgeColor = Color(0xFF4C1D95)),
        "ace" to SPEC_RAR,
        "arj" to SPEC_RAR,
        "lzh" to SPEC_ZIP,

        // Images
        "jpg" to photoSpec("JPG"),
        "jpeg" to photoSpec("JPEG"),
        "png" to photoSpec("PNG", Color(0xFF2DD4BF), Color(0xFF0284C7)),
        "webp" to photoSpec("WEBP", Color(0xFF60A5FA), Color(0xFF2563EB)),
        "gif" to photoSpec("GIF", Color(0xFFC084FC), Color(0xFF7E22CE)),
        "bmp" to photoSpec("BMP", Color(0xFF60A5FA), Color(0xFF1E40AF)),
        "svg" to SPEC_SVG,
        "tiff" to photoSpec("TIFF", Color(0xFF818CF8), Color(0xFF3730A3)),
        "tif" to photoSpec("TIF", Color(0xFF818CF8), Color(0xFF3730A3)),
        "heic" to photoSpec("HEIC", Color(0xFF38BDF8), Color(0xFF0369A1)),
        "heif" to photoSpec("HEIF", Color(0xFF38BDF8), Color(0xFF0369A1)),
        "ico" to photoSpec("ICO", Color(0xFF4ADE80), Color(0xFF0D9488)),
        "avif" to photoSpec("AVIF", Color(0xFF38BDF8), Color(0xFF1D4ED8)),
        "raw" to photoSpec("RAW", Color(0xFF64748B), Color(0xFF1E293B)),
        "dng" to photoSpec("DNG", Color(0xFF64748B), Color(0xFF1E293B)),
        "cr2" to photoSpec("CR2", Color(0xFF64748B), Color(0xFF1E293B)),
        "cr3" to photoSpec("CR3", Color(0xFF64748B), Color(0xFF1E293B)),
        "nef" to photoSpec("NEF", Color(0xFF64748B), Color(0xFF1E293B)),
        "arw" to photoSpec("ARW", Color(0xFF64748B), Color(0xFF1E293B)),
        "orf" to photoSpec("ORF", Color(0xFF64748B), Color(0xFF1E293B)),
        "rw2" to photoSpec("RW2", Color(0xFF64748B), Color(0xFF1E293B)),
        "raf" to photoSpec("RAF", Color(0xFF64748B), Color(0xFF1E293B)),

        // Audio
        "mp3" to SPEC_MP3,
        "wav" to SPEC_WAV,
        "flac" to SPEC_FLAC,
        "aac" to SPEC_AAC,
        "m4a" to SPEC_M4A,
        "m4b" to audioSpec("M4B", FileIconGlyph.AUDIO_NOTE, Color(0xFFFB7185), Color(0xFFBE123C)),
        "m4p" to audioSpec("M4P", FileIconGlyph.AUDIO_NOTE, Color(0xFFFB7185), Color(0xFFBE123C)),
        "ogg" to SPEC_OGG,
        "oga" to audioSpec("OGA", FileIconGlyph.AUDIO_WAVE, Color(0xFF38BDF8), Color(0xFF0369A1)),
        "opus" to SPEC_OPUS,
        "wma" to SPEC_WMA,
        "amr" to audioSpec("AMR", FileIconGlyph.AUDIO_WAVE, Color(0xFF2DD4BF), Color(0xFF0F766E)),
        "mid" to audioSpec("MID", FileIconGlyph.AUDIO_NOTE, Color(0xFFA78BFA), Color(0xFF5B21B6)),
        "midi" to audioSpec("MIDI", FileIconGlyph.AUDIO_NOTE, Color(0xFFA78BFA), Color(0xFF5B21B6)),
        "aiff" to audioSpec("AIFF", FileIconGlyph.AUDIO_WAVE, Color(0xFF818CF8), Color(0xFF3730A3)),
        "aif" to audioSpec("AIF", FileIconGlyph.AUDIO_WAVE, Color(0xFF818CF8), Color(0xFF3730A3)),
        "alac" to audioSpec("ALAC", FileIconGlyph.AUDIO_EQ, Color(0xFF60A5FA), Color(0xFF1E40AF)),
        "mka" to audioSpec("MKA", FileIconGlyph.AUDIO_EQ, Color(0xFFC084FC), Color(0xFF6B21A8)),

        // Video
        "mp4" to SPEC_MP4,
        "m4v" to videoSpec("M4V", FileIconGlyph.VIDEO_PLAY_CIRCLE, Color(0xFFD946EF), Color(0xFF7E22CE)),
        "mkv" to SPEC_MKV,
        "avi" to SPEC_AVI,
        "mov" to SPEC_MOV,
        "webm" to SPEC_WEBM,
        "mpeg" to videoSpec("MPEG", FileIconGlyph.VIDEO_CLAPPER, Color(0xFF818CF8), Color(0xFF3730A3)),
        "mpg" to videoSpec("MPG", FileIconGlyph.VIDEO_CLAPPER, Color(0xFF818CF8), Color(0xFF3730A3)),
        "3gp" to videoSpec("3GP", FileIconGlyph.VIDEO_PLAY_CIRCLE, Color(0xFFA855F7), Color(0xFF6D28D9)),
        "wmv" to videoSpec("WMV", FileIconGlyph.VIDEO_PLAY_BOX, Color(0xFF3B82F6), Color(0xFF1E3A8A)),
        "flv" to videoSpec("FLV", FileIconGlyph.VIDEO_PLAY_BOX, Color(0xFFF43F5E), Color(0xFF9F1239)),
        "ts" to SPEC_AVI,
        "mts" to videoSpec("MTS", FileIconGlyph.VIDEO_CLAPPER, Color(0xFF60A5FA), Color(0xFF1D4ED8)),
        "m2ts" to videoSpec("M2TS", FileIconGlyph.VIDEO_CLAPPER, Color(0xFF60A5FA), Color(0xFF1D4ED8)),
        "vob" to videoSpec("VOB", FileIconGlyph.VIDEO_CLAPPER, Color(0xFF7C3AED), Color(0xFF4C1D95)),
        "ogv" to videoSpec("OGV", FileIconGlyph.VIDEO_PLAY_CIRCLE, Color(0xFF6366F1), Color(0xFF3730A3)),

        // Android packages
        "apk" to SPEC_APK,
        "apks" to splitApkSpec("APKS"),
        "xapk" to splitApkSpec("XAPK"),
        "apkm" to splitApkSpec("APKM"),
        "aab" to splitApkSpec("AAB"),

        // Programming & Configuration
        "html" to SPEC_HTML,
        "htm" to coloredCodeSpec("HTM", Color(0xFF38BDF8), Color(0xFF0284C7), Color(0xFF0369A1)),
        "xhtml" to coloredCodeSpec("XHTML", Color(0xFF38BDF8), Color(0xFF0284C7), Color(0xFF0369A1)),
        "css" to coloredCodeSpec("CSS", Color(0xFF60A5FA), Color(0xFF1D4ED8), Color(0xFF1E3A8A)),
        "scss" to coloredCodeSpec("SCSS", Color(0xFFF472B6), Color(0xFFBE185D), Color(0xFF831843)),
        "sass" to coloredCodeSpec("SASS", Color(0xFFF472B6), Color(0xFFBE185D), Color(0xFF831843)),
        "less" to coloredCodeSpec("LESS", Color(0xFF60A5FA), Color(0xFF1E40AF), Color(0xFF1E3A8A)),
        "js" to coloredCodeSpec("JS", Color(0xFFFDE047), Color(0xFFEAB308), Color(0xFFCA8A04), FileIconGlyph.BRACES, light = true),
        "mjs" to coloredCodeSpec("MJS", Color(0xFFFDE047), Color(0xFFEAB308), Color(0xFFCA8A04), FileIconGlyph.BRACES, light = true),
        "cjs" to coloredCodeSpec("CJS", Color(0xFFFDE047), Color(0xFFEAB308), Color(0xFFCA8A04), FileIconGlyph.BRACES, light = true),
        "jsx" to coloredCodeSpec("JSX", Color(0xFF38BDF8), Color(0xFF0284C7), Color(0xFF0369A1), FileIconGlyph.CODE_TAGS),
        "ts" to coloredCodeSpec("TS", Color(0xFF60A5FA), Color(0xFF1D4ED8), Color(0xFF1E3A8A)),
        "tsx" to coloredCodeSpec("TSX", Color(0xFF60A5FA), Color(0xFF1D4ED8), Color(0xFF1E3A8A)),
        "json" to SPEC_JSON,
        "jsonc" to coloredCodeSpec("JSONC", Color(0xFFC084FC), Color(0xFF7E22CE), Color(0xFF581C87), FileIconGlyph.BRACES),
        "xml" to SPEC_XML,
        "yaml" to coloredCodeSpec("YAML", Color(0xFF2DD4BF), Color(0xFF0F766E), Color(0xFF115E59)),
        "yml" to coloredCodeSpec("YML", Color(0xFF2DD4BF), Color(0xFF0F766E), Color(0xFF115E59)),
        "toml" to silverCodeSpec("TOML"),
        "java" to coloredCodeSpec("JAVA", Color(0xFFF87171), Color(0xFFB91C1C), Color(0xFF7F1D1D)),
        "kt" to coloredCodeSpec("KT", Color(0xFFA78BFA), Color(0xFF5B21B6), Color(0xFF4C1D95)),
        "kts" to coloredCodeSpec("KTS", Color(0xFFA78BFA), Color(0xFF5B21B6), Color(0xFF4C1D95)),
        "py" to coloredCodeSpec("PY", Color(0xFF3B82F6), Color(0xFF1E3A8A), Color(0xFF172554)),
        "pyw" to coloredCodeSpec("PYW", Color(0xFF3B82F6), Color(0xFF1E3A8A), Color(0xFF172554)),
        "c" to silverCodeSpec("C"),
        "cpp" to silverCodeSpec("C++"),
        "cc" to silverCodeSpec("C++"),
        "h" to silverCodeSpec("H"),
        "hpp" to silverCodeSpec("HPP"),
        "cs" to coloredCodeSpec("C#", Color(0xFF8B5CF6), Color(0xFF4C1D95), Color(0xFF2E1065)),
        "php" to coloredCodeSpec("PHP", Color(0xFF818CF8), Color(0xFF4338CA), Color(0xFF312E81)),
        "go" to coloredCodeSpec("GO", Color(0xFF38BDF8), Color(0xFF0369A1), Color(0xFF0C4A6E)),
        "rs" to coloredCodeSpec("RS", Color(0xFFFB923C), Color(0xFFC2410C), Color(0xFF9A3412)),
        "swift" to coloredCodeSpec("SWIFT", Color(0xFFFB923C), Color(0xFFEA580C), Color(0xFF9A3412)),
        "dart" to coloredCodeSpec("DART", Color(0xFF38BDF8), Color(0xFF0284C7), Color(0xFF075985)),
        "rb" to coloredCodeSpec("RB", Color(0xFFF87171), Color(0xFFBE123C), Color(0xFF881337)),
        "sql" to SPEC_SQL,
        "sh" to coloredCodeSpec("SH", Color(0xFF475569), Color(0xFF0F172A), Color(0xFF020617), FileIconGlyph.TERMINAL_PROMPT),
        "bash" to coloredCodeSpec("BASH", Color(0xFF475569), Color(0xFF0F172A), Color(0xFF020617), FileIconGlyph.TERMINAL_PROMPT),
        "zsh" to coloredCodeSpec("ZSH", Color(0xFF475569), Color(0xFF0F172A), Color(0xFF020617), FileIconGlyph.TERMINAL_PROMPT),
        "bat" to configSpec("BAT"),
        "cmd" to configSpec("CMD"),
        "ps1" to coloredCodeSpec("PS1", Color(0xFF3B82F6), Color(0xFF1E3A8A), Color(0xFF172554), FileIconGlyph.TERMINAL_PROMPT),
        "gradle" to coloredCodeSpec("GRDL", Color(0xFF2DD4BF), Color(0xFF0F766E), Color(0xFF115E59)),
        "ini" to configSpec("INI"),
        "cfg" to configSpec("CFG"),
        "conf" to configSpec("CONF"),
        "config" to configSpec("CFG"),
        "properties" to configSpec("PROP"),
        "env" to configSpec("ENV"),
        "gitignore" to configSpec("GIT"),
        "log" to SPEC_LOG,

        // System & Miscellaneous
        "exe" to windowsExeSpec("EXE"),
        "msi" to windowsExeSpec("MSI"),
        "dll" to libSpec("DLL"),
        "so" to libSpec("SO"),
        "jar" to coloredCodeSpec("JAR", Color(0xFFFB923C), Color(0xFFB45309), Color(0xFF78350F), FileIconGlyph.BRACES),
        "dex" to binarySpec("DEX"),
        "deb" to FileIconSpec(FileIconShape.ARCHIVE_BOX, FileIconGlyph.NONE, Color(0xFFF87171), Color(0xFFB91C1C), badgeLabel = "DEB", badgeColor = Color(0xFF7F1D1D)),
        "rpm" to FileIconSpec(FileIconShape.ARCHIVE_BOX, FileIconGlyph.NONE, Color(0xFFFB923C), Color(0xFFC2410C), badgeLabel = "RPM", badgeColor = Color(0xFF7C2D12)),
        "appimage" to binarySpec("APP"),
        "elf" to binarySpec("ELF"),
        "bin" to binarySpec("BIN"),
        "dat" to binarySpec("DAT"),
        "iso" to diskSpec("ISO"),
        "img" to diskSpec("IMG"),
        "dmg" to diskSpec("DMG"),
        "vhd" to diskSpec("VHD"),
        "vhdx" to diskSpec("VHDX"),
        "vmdk" to diskSpec("VMDK"),
        "cue" to diskSpec("CUE"),
        "nrg" to diskSpec("NRG"),
        "db" to dbSpec("DB"),
        "sqlite" to dbSpec("SQLITE"),
        "sqlite3" to dbSpec("SQL3"),
        "realm" to dbSpec("REALM"),
        "mdb" to dbSpec("MDB"),
        "accdb" to dbSpec("ACCDB"),
        "dbf" to dbSpec("DBF"),
        "ldb" to dbSpec("LDB"),
        "ttf" to fontSpec("TTF"),
        "otf" to fontSpec("OTF"),
        "woff" to fontSpec("WOFF"),
        "woff2" to fontSpec("WOFF2"),
        "eot" to fontSpec("EOT"),
        "fon" to fontSpec("FON"),
        "bak" to SPEC_BACKUP,
        "backup" to SPEC_BACKUP,
        "old" to SPEC_BACKUP,
        "tmp" to SPEC_TEMP,
        "temp" to SPEC_TEMP,
        "lnk" to shortcutSpec("LNK"),
        "url" to shortcutSpec("URL"),
        "desktop" to shortcutSpec("LNK"),
        "webloc" to shortcutSpec("URL"),
    )

    fun resolveFolderKind(
        folderName: String,
        isOpen: Boolean = false,
        isEmpty: Boolean = false,
        isParent: Boolean = false,
        isHidden: Boolean = false,
        isLocked: Boolean = false,
        isFavorite: Boolean = false,
    ): FolderVisualKind {
        if (isParent || folderName == "..") return FolderVisualKind.PARENT
        val lower = folderName.trim().lowercase(Locale.ROOT)
        if (isLocked) return FolderVisualKind.LOCKED
        return when {
            lower == "download" || lower == "downloads" || folderName == "التنزيلات" -> FolderVisualKind.DOWNLOADS
            lower == "documents" || lower == "docs" || folderName == "المستندات" -> FolderVisualKind.DOCUMENTS
            lower == "pictures" || lower == "images" || lower == "photos" || folderName == "الصور" -> FolderVisualKind.PICTURES
            lower == "dcim" || lower == "camera" || lower == "screenshots" -> FolderVisualKind.CAMERA
            lower == "music" || lower == "audio" || lower == "ringtones" || folderName == "الموسيقى" -> FolderVisualKind.MUSIC
            lower == "videos" || lower == "movies" || folderName == "الفيديو" -> FolderVisualKind.VIDEOS
            lower == "archives" || lower == "compressed" || lower == "zips" -> FolderVisualKind.ARCHIVES
            lower == "android" -> FolderVisualKind.ANDROID
            lower == "recent" || lower == "recents" -> FolderVisualKind.RECENT
            isFavorite -> FolderVisualKind.FAVORITE
            isHidden || lower.startsWith(".") -> FolderVisualKind.HIDDEN
            isOpen -> FolderVisualKind.OPEN
            isEmpty -> FolderVisualKind.EMPTY
            else -> FolderVisualKind.STANDARD
        }
    }

    fun resolveStorageRootKind(root: StorageRoot): StorageRootVisualKind {
        if (root.isAppPrivate) return StorageRootVisualKind.APP_PRIVATE
        val combined = "${root.id} ${root.title} ${root.path}".lowercase(Locale.ROOT)
        return when {
            "usb" in combined || "otg" in combined -> StorageRootVisualKind.USB_STORAGE
            root.isRemovable || "sd" in combined -> StorageRootVisualKind.SD_CARD
            else -> StorageRootVisualKind.INTERNAL_STORAGE
        }
    }

    fun resolveFileIconSpec(item: FileItem): FileIconSpec {
        val ext = item.extension.trim().trimStart('.').lowercase(Locale.ROOT)
            .ifEmpty { iconExtension(item.name) }
        return resolveByExtensionAndCategory(ext, item.category)
    }

    fun resolveFileIconSpec(fileName: String, mimeType: String? = null): FileIconSpec {
        val ext = iconExtension(fileName)
        val cat = FileCategory.fromNameAndMime(fileName, isDirectory = false, mimeType = mimeType)
        return resolveByExtensionAndCategory(ext, cat)
    }

    private fun iconExtension(fileName: String): String =
        FileCategory.extractCompoundExtension(fileName).ifEmpty {
            if (fileName.equals(".env", ignoreCase = true)) "env" else ""
        }

    fun resolveByExtensionAndCategory(extension: String, category: FileCategory): FileIconSpec {
        val ext = extension.trim().trimStart('.').lowercase(Locale.ROOT)
        EXTENSION_SPECS[ext]?.let { return it }

        val shortBadge = ext.uppercase(Locale.ROOT).takeIf { it.isNotEmpty() && it.length <= 4 }.orEmpty()
        return when (category) {
            FileCategory.PDF -> SPEC_PDF
            FileCategory.PSD -> SPEC_PSD
            FileCategory.AI -> SPEC_AI
            FileCategory.DOC -> docSpec(shortBadge.ifEmpty { "DOC" })
            FileCategory.EBOOK -> ebookSpec(shortBadge.ifEmpty { "BOOK" })
            FileCategory.XLS -> xlsSpec(shortBadge.ifEmpty { "XLS" })
            FileCategory.PPT -> pptSpec(shortBadge.ifEmpty { "PPT" }, FileIconGlyph.PIE_CHART)
            FileCategory.ZIP -> SPEC_ZIP.copy(badgeLabel = shortBadge.ifEmpty { "ZIP" })
            FileCategory.APK -> SPEC_APK.copy(badgeLabel = shortBadge.ifEmpty { "APK" })
            FileCategory.IMAGE -> photoSpec(shortBadge.ifEmpty { "IMG" })
            FileCategory.VIDEO -> videoSpec(shortBadge.ifEmpty { "VID" }, FileIconGlyph.VIDEO_PLAY_CIRCLE, Color(0xFFD946EF), Color(0xFF7E22CE))
            FileCategory.AUDIO -> audioSpec(shortBadge.ifEmpty { "AUD" }, FileIconGlyph.AUDIO_NOTE, Color(0xFFF472B6), Color(0xFFBE185D))
            FileCategory.TEXT -> SPEC_TXT.copy(badgeLabel = shortBadge.ifEmpty { "TXT" })
            FileCategory.CODE -> silverCodeSpec(shortBadge.ifEmpty { "CODE" })
            FileCategory.FONT -> fontSpec(shortBadge.ifEmpty { "FONT" })
            FileCategory.DISK_IMAGE -> diskSpec(shortBadge.ifEmpty { "ISO" })
            FileCategory.DATABASE -> dbSpec(shortBadge.ifEmpty { "DB" })
            FileCategory.EXECUTABLE -> binarySpec(shortBadge.ifEmpty { "BIN" })
            FileCategory.SHORTCUT -> shortcutSpec(shortBadge.ifEmpty { "LNK" })
            FileCategory.FOLDER -> SPEC_UNKNOWN
            FileCategory.UNKNOWN -> if (shortBadge.isNotEmpty()) {
                SPEC_UNKNOWN.copy(badgeLabel = shortBadge)
            } else {
                SPEC_UNKNOWN
            }
        }
    }
}
