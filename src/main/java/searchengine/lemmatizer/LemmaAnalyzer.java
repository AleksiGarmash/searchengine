package searchengine.lemmatizer;

import org.apache.lucene.morphology.LuceneMorphology;
import org.apache.lucene.morphology.russian.RussianLuceneMorphology;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;

@Slf4j
@Component
public class LemmaAnalyzer {

    private static final String[] PARTICLES = {"МЕЖД", "СОЮЗ", "ПРЕДЛ", "ЧАСТ"};

    private final LuceneMorphology luceneMorphology;

    public LemmaAnalyzer() {
        try {
            this.luceneMorphology = new RussianLuceneMorphology();
        } catch (Exception e) {
            throw new RuntimeException("Failed to init LuceneMorphology", e);
        }
    }

    /**
     * Разбирает текст на леммы и считает количество вхождений каждой.
     * Исключает служебные части речи.
     */
    public Map<String, Integer> collectLemmas(String text) {
        if (text == null) return Collections.emptyMap();

        Map<String, Integer> lemmas = new HashMap<>();
        String[] words = extractWords(text);

        for (String word : words) {
            if (word.isBlank()) continue;
            List<String> normalForms = getNormalForms(word);

            for (String lemma : normalForms) {
                lemmas.merge(lemma, 1, Integer::sum);
            }
        }

        return lemmas;
    }

    /**
     * Возвращает список лемм для слова (или пустой список если служебная часть речи).
     */
    public List<String> getNormalForms(String word) {
        if (word == null || word.isBlank()) {
            return Collections.emptyList();
        }

        String lower = word.toLowerCase(Locale.ROOT);
        if (!lower.matches("[а-яё]+")) {
            return Collections.emptyList();
        }

        try {
            List<String> morphInfo = luceneMorphology.getMorphInfo(lower);
            if (hasPractical(morphInfo)) {
                return Collections.emptyList();
            }
            return luceneMorphology.getNormalForms(lower);
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    /**
     * Возвращает Set уникальных лемм из текста.
     */
    public Set<String> getLemmasSet(String text) {
        return collectLemmas(text).keySet();
    }

    /**
     * Очищает HTML от тегов.
     */
    public String cleanHtml(String html) {
        if (html == null) return "";
        return org.jsoup.Jsoup.parse(html).text();
    }

    private String[] extractWords(String text) {
        String cleaned = cleanHtml(text);
        return cleaned.toLowerCase(Locale.ROOT)
                .replaceAll("[^а-яё\\s]", " ")
                .split("\\s+");
    }

    private boolean hasPractical(List<String> morphInfo) {
        for (String info : morphInfo) {
            for (String particle :  PARTICLES) {
                if (info.toUpperCase().contains(particle)) {
                    return true;
                }
            }
        }
        return false;
    }
}
