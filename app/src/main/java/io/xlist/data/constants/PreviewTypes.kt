package io.xlist.data.constants

/**
 * 支持预览的文件类型（照搬 Flutter 版 lib/constants/preview.dart）。
 */
object PreviewTypes {
    val IMAGE: Set<String> = setOf(
        "jpg", "jpeg", "png", "gif", "svg", "ico", "tiff", "bmp", "swf", "webp",
    )

    val VIDEO: Set<String> = setOf(
        "mp4", "mkv", "avi", "mov", "rmvb", "webm", "wmv", "flv", "3gp",
        "mpeg", "mpg", "rm", "m4v", "f4v", "vob", "mts", "ts", "strm", "m3u8",
    )

    val AUDIO: Set<String> = setOf(
        "mp3", "wav", "flac", "ac3", "aiff", "ape", "aac", "ogg", "wma", "m4a", "opus",
    )

    val CODE: Set<String> = setOf(
        "txt", "md", "json", "xml", "js", "css", "html", "htm", "c", "h", "dart",
        "go", "java", "kt", "lua", "cpp", "hpp", "sql", "php", "py", "rb", "sh",
        "m", "swift", "vue", "graphql", "solidity",
    )

    val DOCUMENT: Set<String> = setOf(
        "doc", "docx", "xls", "xlsx", "ppt", "pptx", "pdf",
    ) + CODE

    /** 代码扩展名 → 高亮语言（照搬 kCodeLanguages） */
    val CODE_LANGUAGES: Map<String, String> = mapOf(
        "txt" to "", "md" to "markdown", "json" to "json", "xml" to "xml",
        "js" to "javascript", "css" to "css", "html" to "xml", "htm" to "xml",
        "c" to "cpp", "h" to "cpp", "dart" to "dart", "go" to "go",
        "java" to "java", "kt" to "kotlin", "lua" to "lua", "cpp" to "cpp",
        "hpp" to "cpp", "sql" to "sql", "php" to "php", "py" to "python",
        "rb" to "ruby", "sh" to "bash", "m" to "objectivec", "swift" to "swift",
        "vue" to "vue", "graphql" to "graphql", "solidity" to "solidity",
    )
}
