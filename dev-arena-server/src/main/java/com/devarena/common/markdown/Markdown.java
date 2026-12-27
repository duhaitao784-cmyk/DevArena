package com.devarena.common.markdown;

import java.util.regex.Pattern;

/** 外部文本只作为行内正文，防止插入新标题、HTML 或外部图片。 */
public final class Markdown {

    private static final Pattern WHITESPACE = Pattern.compile("[\\p{Cc}\\p{Z}]+");

    private Markdown() {
    }

    public static String plain(String input) {
        var text = new StringBuilder();
        String line = WHITESPACE.matcher(input).replaceAll(" ").strip();
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if ("\\`*_[]()<>!#|~&$".indexOf(c) >= 0) {
                text.append('\\');
            }
            text.append(c);
        }
        return text.toString();
    }
}
