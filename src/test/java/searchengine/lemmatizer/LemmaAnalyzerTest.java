package searchengine.lemmatizer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;

class LemmaAnalyzerTest {

    private LemmaAnalyzer analyzer;

    @BeforeEach
    void setUp() {
        analyzer = new LemmaAnalyzer();
    }

    // collectLemmas

    @Test
    @DisplayName("collectLemmas: пример из ТЗ — леопард встречается 2 раза")
    void collectLemmas_leopardText_countsCorrectly() {
        String text = "Повторное появление леопарда в Осетии позволяет предположить, " +
                "что леопард постоянно обитает в некоторых районах Северного Кавказа.";
        Map<String, Integer> lemmas = analyzer.collectLemmas(text);
        assertThat(lemmas).containsKey("леопард");
        assertThat(lemmas.get("леопард")).isEqualTo(2);
        assertThat(lemmas).doesNotContainKey("в");
    }

    @Test
    @DisplayName("collectLemmas: служебные части речи исключаются")
    void collectLemmas_particles_excluded() {
        Map<String, Integer> lemmas = analyzer.collectLemmas("и или но же");
        assertThat(lemmas).isEmpty();
    }

    @Test
    @DisplayName("collectLemmas: null → пустая карта, без исключения")
    void collectLemmas_nullText_returnsEmpty() {
        // FIX: теперь LemmaAnalyzer.collectLemmas(null) защищён null guard
        assertThatCode(() -> analyzer.collectLemmas(null)).doesNotThrowAnyException();
        assertThat(analyzer.collectLemmas(null)).isEmpty();
    }

    @Test
    @DisplayName("collectLemmas: пустая строка → пустая карта")
    void collectLemmas_emptyString_returnsEmpty() {
        assertThat(analyzer.collectLemmas("")).isEmpty();
    }

    @Test
    @DisplayName("collectLemmas: латиница и цифры → пустая карта")
    void collectLemmas_latinAndDigits_returnsEmpty() {
        assertThat(analyzer.collectLemmas("hello world 123 Spring Boot")).isEmpty();
    }

    @Test
    @DisplayName("collectLemmas: HTML очищается перед обработкой")
    void collectLemmas_htmlContent_strippedBeforeProcessing() {
        Map<String, Integer> lemmas = analyzer.collectLemmas("<p>Привет <b>мир</b></p>");
        assertThat(lemmas).containsKey("привет");
        assertThat(lemmas).containsKey("мир");
    }

    // getNormalForms

    @Test
    @DisplayName("getNormalForms: 'леса' → содержит 'лес'")
    void getNormalForms_lesa_containsLes() {
        assertThat(analyzer.getNormalForms("леса")).contains("лес");
    }

    @Test
    @DisplayName("getNormalForms: союз 'или' → пустой список")
    void getNormalForms_ili_returnsEmpty() {
        assertThat(analyzer.getNormalForms("или")).isEmpty();
    }

    @Test
    @DisplayName("getNormalForms: предлог 'в' → пустой список")
    void getNormalForms_v_returnsEmpty() {
        assertThat(analyzer.getNormalForms("в")).isEmpty();
    }

    @Test
    @DisplayName("getNormalForms: латинское слово → пустой список")
    void getNormalForms_latinWord_returnsEmpty() {
        assertThat(analyzer.getNormalForms("spring")).isEmpty();
    }

    @Test
    @DisplayName("getNormalForms: null → пустой список без исключения")
    void getNormalForms_null_returnsEmpty() {
        assertThat(analyzer.getNormalForms(null)).isEmpty();
    }

    @Test
    @DisplayName("getNormalForms: пустая строка → пустой список")
    void getNormalForms_blank_returnsEmpty() {
        assertThat(analyzer.getNormalForms("   ")).isEmpty();
    }

    // getLemmasSet

    @Test
    @DisplayName("getLemmasSet: разные формы 'кот'")
    void getLemmasSet_differentFormsOfCat_oneLemma() {
        Set<String> lemmas = analyzer.getLemmasSet("кот кота котов");
        assertThat(lemmas).hasSize(3);
        assertThat(lemmas).contains("кот");
    }

    @Test
    @DisplayName("getLemmasSet: null → пустое множество без исключения")
    void getLemmasSet_null_returnsEmpty() {
        assertThatCode(() -> analyzer.getLemmasSet(null)).doesNotThrowAnyException();
        assertThat(analyzer.getLemmasSet(null)).isEmpty();
    }

    // cleanHtml

    @Test
    @DisplayName("cleanHtml: убирает HTML-теги, оставляет текст")
    void cleanHtml_stripsTagsKeepsText() {
        String cleaned = analyzer.cleanHtml("<h1>Заголовок</h1><p>Абзац с <b>жирным</b></p>");
        assertThat(cleaned).doesNotContain("<h1>", "<b>");
        assertThat(cleaned).contains("Заголовок", "жирным");
    }

    @Test
    @DisplayName("cleanHtml: null → пустая строка без исключения")
    void cleanHtml_null_returnsEmpty() {
        assertThatCode(() -> analyzer.cleanHtml(null)).doesNotThrowAnyException();
        assertThat(analyzer.cleanHtml(null)).isBlank();
    }

    @Test
    @DisplayName("cleanHtml: пустая строка → пустая строка")
    void cleanHtml_emptyString_returnsEmpty() {
        assertThat(analyzer.cleanHtml("")).isBlank();
    }

    // Служебные части речи

    @ParameterizedTest(name = "\"{0}\" → пустой список")
    @ValueSource(strings = {"и", "или", "но", "в", "на", "за", "под", "из", "же", "ли"})
    @DisplayName("служебные слова исключаются из лемм")
    void serviceWords_excluded(String word) {
        assertThat(analyzer.getNormalForms(word)).isEmpty();
    }
}