package com.flab.coongyapay.common.util;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * 상대방 이름 마스킹. 공백으로 나눈 단어마다 1자는 "*", 2자는 첫 글자 + "*",
 * 3자 이상은 첫 글자와 끝 글자만 남긴다. (예: 김수 → 김*, 남궁민수 → 남**수, John Smith → J**n S***h)
 */
public class NameMasker {

    private static final String MASK = "*";
    private static final String WORD_DELIMITER = " ";
    private static final String WHITESPACES = "\\s+";

    private NameMasker() {}

    public static String mask(String name) {
        return Arrays.stream(name.trim().split(WHITESPACES))
                .map(NameMasker::maskWord)
                .collect(Collectors.joining(WORD_DELIMITER));
    }

    private static String maskWord(String word) {
        int length = word.length();
        if (length <= 1) {
            return MASK;
        }
        if (length == 2) {
            return word.charAt(0) + MASK;
        }
        return word.charAt(0) + MASK.repeat(length - 2) + word.charAt(length - 1);
    }
}
