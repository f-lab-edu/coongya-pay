package com.flab.coongyapay.common.util;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class NameMaskerTest {

    @ParameterizedTest
    @CsvSource({
            "김, *",
            "김수, 김*",
            "샐리박, 샐*박",
            "남궁민수, 남**수",
            "John Smith, J**n S***h",
            "'  Jo   Kim ', J* K*m"
    })
    void 단어마다_첫글자와_끝글자만_남기고_마스킹한다(String name, String expected) {
        Assertions.assertThat(NameMasker.mask(name)).isEqualTo(expected);
    }
}
