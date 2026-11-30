package com.trabalhaki.backend.service;

import com.trabalhaki.backend.exception.ProfanityException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;

@Slf4j
@Service
public class ContentModerationService {

    private static final String PROFANITY_RESOURCE = "moderation/profanity-pt-en.txt";
    private static final String WHITELIST_RESOURCE = "moderation/whitelist-pt-en.txt";

    private final Set<String> singleTerms = new HashSet<>();
    private final Set<String> collapsedSingleTerms = new HashSet<>();
    private final List<String> multiWordPhrases = new ArrayList<>();
    private final Set<String> whitelist = new HashSet<>();

    public ContentModerationService() {
        loadProfanityList();
        loadWhitelist();
        log.info("ContentModerationService inicializado: {} termos simples, {} expressões compostas, {} termos na whitelist",
                singleTerms.size(), multiWordPhrases.size(), whitelist.size());
    }

    public boolean containsProfanity(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return false;
        }

        String cleaned = stripInvisibleAndAccents(rawText).toLowerCase(Locale.ROOT);
        String[] rawTokens = cleaned.split("\\s+");

        List<String> normalizedWords = new ArrayList<>();
        List<String> collapsedWords = new ArrayList<>();
        List<SingleCharToken> singleCharTokens = new ArrayList<>();

        for (int i = 0; i < rawTokens.length; i++) {
            String rawToken = rawTokens[i];
            if (rawToken.isEmpty() || !hasLetterOrLeetAnchor(rawToken)) {
                continue;
            }

            String leetToken = applyLeetspeak(rawToken);
            String joinedLetters = leetToken.replaceAll("[^a-z]", "");
            if (joinedLetters.isEmpty()) {
                continue;
            }

            String collapsed = collapseRepeats(joinedLetters);

            if (!whitelist.contains(joinedLetters)) {
                if (singleTerms.contains(joinedLetters) || collapsedSingleTerms.contains(collapsed)) {
                    return true;
                }

                // Verifica sub-tokens separados por pontuação (ex: "dev/puta", "java-merda")
                String[] subTokens = leetToken.split("[^a-z]+");
                for (String sub : subTokens) {
                    if (sub.isEmpty() || whitelist.contains(sub)) {
                        continue;
                    }
                    if (singleTerms.contains(sub) || collapsedSingleTerms.contains(collapseRepeats(sub))) {
                        return true;
                    }
                }
            }

            normalizedWords.add(joinedLetters);
            collapsedWords.add(collapsed);

            if (joinedLetters.length() == 1 && !rawToken.contains("+") && !rawToken.contains("#")) {
                singleCharTokens.add(new SingleCharToken(normalizedWords.size() - 1, joinedLetters));
            }
        }

        // Detecta letras espaçadas ("f u c k", "p u t a", "c u", "f d p")
        if (hasSpacedProfanity(singleCharTokens)) {
            return true;
        }

        // Detecta expressões compostas ("filho da puta", "vai se foder", etc.)
        if (!multiWordPhrases.isEmpty() && !normalizedWords.isEmpty()) {
            String paddedSentence = " " + String.join(" ", normalizedWords) + " ";
            String paddedCollapsed = " " + String.join(" ", collapsedWords) + " ";
            for (String phrase : multiWordPhrases) {
                if (paddedSentence.contains(" " + phrase + " ")
                        || paddedCollapsed.contains(" " + collapseRepeats(phrase) + " ")) {
                    return true;
                }
            }
        }

        return false;
    }

    public void assertClean(String rawText, String fieldName) {
        if (containsProfanity(rawText)) {
            throw new ProfanityException(fieldName);
        }
    }

    private boolean hasSpacedProfanity(List<SingleCharToken> tokens) {
        if (tokens.size() < 2) {
            return false;
        }
        int idx = 0;
        while (idx < tokens.size()) {
            StringBuilder sb = new StringBuilder(tokens.get(idx).letter());
            int end = idx;
            while (end + 1 < tokens.size() && tokens.get(end + 1).wordIndex() == tokens.get(end).wordIndex() + 1) {
                end++;
                sb.append(tokens.get(end).letter());
            }
            if (end > idx) {
                String joined = sb.toString();
                if (!whitelist.contains(joined)
                        && (singleTerms.contains(joined) || collapsedSingleTerms.contains(collapseRepeats(joined)))) {
                    return true;
                }
            }
            idx = end + 1;
        }
        return false;
    }

    private static String stripInvisibleAndAccents(String input) {
        String noInvisible = input.replaceAll("[\\u200B-\\u200D\\uFEFF\\u00AD\\u2060\\u180E]", "");
        return Normalizer.normalize(noInvisible, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
    }

    private static boolean hasLetterOrLeetAnchor(String token) {
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if ((c >= 'a' && c <= 'z') || c == '@' || c == '$' || c == '!') {
                return true;
            }
        }
        return false;
    }

    private static String applyLeetspeak(String token) {
        StringBuilder sb = new StringBuilder(token.length());
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            sb.append(switch (c) {
                case '0' -> 'o';
                case '1', '!' -> 'i';
                case '3' -> 'e';
                case '4', '@' -> 'a';
                case '5', '$' -> 's';
                case '7' -> 't';
                default -> c;
            });
        }
        return sb.toString();
    }

    private static String collapseRepeats(String input) {
        return input.replaceAll("(.)\\1+", "$1");
    }

    private void loadProfanityList() {
        for (String line : readResourceLines(PROFANITY_RESOURCE)) {
            String norm = stripInvisibleAndAccents(line).toLowerCase(Locale.ROOT).trim().replaceAll("\\s+", " ");
            if (norm.isEmpty()) continue;
            if (norm.contains(" ")) {
                multiWordPhrases.add(norm);
            } else {
                String alphaOnly = norm.replaceAll("[^a-z]", "");
                if (!alphaOnly.isEmpty()) {
                    singleTerms.add(alphaOnly);
                    collapsedSingleTerms.add(collapseRepeats(alphaOnly));
                }
            }
        }
    }

    private void loadWhitelist() {
        for (String line : readResourceLines(WHITELIST_RESOURCE)) {
            String norm = stripInvisibleAndAccents(line).toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
            if (!norm.isEmpty()) {
                whitelist.add(norm);
            }
        }
    }

    private List<String> readResourceLines(String path) {
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new ClassPathResource(path).getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                    lines.add(trimmed);
                }
            }
        } catch (Exception e) {
            log.error("Erro ao carregar recurso de moderação {}: {}", path, e.getMessage(), e);
        }
        return lines;
    }

    private record SingleCharToken(int wordIndex, String letter) {}
}
