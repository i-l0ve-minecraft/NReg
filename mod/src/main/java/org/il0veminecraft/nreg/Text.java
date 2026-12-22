package org.il0veminecraft.nreg;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

/**
 * Преобразование строк с цветовыми кодами '&amp;' (как в Bukkit/Paper) в компоненты Minecraft.
 * Поддерживаются цвета 0-9, a-f, форматы l-o (жирный, курсив, подчёркнутый, зачёркнутый, обфускация)
 * и сброс r.
 */
public final class Text {

    private Text() {}

    public static Component parse(String s) {
        MutableComponent root = Component.empty();
        if (s == null || s.isEmpty()) return root;

        StringBuilder buf = new StringBuilder();
        ChatFormatting color = null;
        boolean bold = false, italic = false, underlined = false, strikethrough = false, obfuscated = false;

        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c == '&' || c == '\u00a7') && i + 1 < s.length()) {
                char code = Character.toLowerCase(s.charAt(i + 1));
                ChatFormatting f = ChatFormatting.getByCode(code);
                if (f != null) {
                    if (buf.length() > 0) {
                        root.append(styled(buf.toString(), color, bold, italic, underlined, strikethrough, obfuscated));
                        buf.setLength(0);
                    }
                    i++;
                    if (f == ChatFormatting.RESET) {
                        color = null;
                        bold = italic = underlined = strikethrough = obfuscated = false;
                    } else if (f.isColor()) {
                        color = f;
                        bold = italic = underlined = strikethrough = obfuscated = false;
                    } else if (f == ChatFormatting.BOLD) {
                        bold = true;
                    } else if (f == ChatFormatting.ITALIC) {
                        italic = true;
                    } else if (f == ChatFormatting.UNDERLINE) {
                        underlined = true;
                    } else if (f == ChatFormatting.STRIKETHROUGH) {
                        strikethrough = true;
                    } else if (f == ChatFormatting.OBFUSCATED) {
                        obfuscated = true;
                    }
                    continue;
                }
            }
            buf.append(c);
        }
        if (buf.length() > 0) {
            root.append(styled(buf.toString(), color, bold, italic, underlined, strikethrough, obfuscated));
        }
        return root;
    }

    private static MutableComponent styled(String text, ChatFormatting color, boolean bold, boolean italic,
                                           boolean underlined, boolean strikethrough, boolean obfuscated) {
        Style style = Style.EMPTY;
        if (color != null) style = style.withColor(color);
        if (bold) style = style.withBold(true);
        if (italic) style = style.withItalic(true);
        if (underlined) style = style.withUnderlined(true);
        if (strikethrough) style = style.withStrikethrough(true);
        if (obfuscated) style = style.withObfuscated(true);
        return Component.literal(text).withStyle(style);
    }

    /** Убирает цветовые коды — для логов. */
    public static String strip(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c == '&' || c == '\u00a7') && i + 1 < s.length()
                    && ChatFormatting.getByCode(Character.toLowerCase(s.charAt(i + 1))) != null) {
                i++;
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }
}
