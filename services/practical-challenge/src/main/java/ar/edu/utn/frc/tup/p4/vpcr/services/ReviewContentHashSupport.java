package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentFileEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HexFormat;

/** Computes the stable SHA-256 representation of a VPCR content version. */
final class ReviewContentHashSupport {
    /** Hash algorithm required by the content contract. */
    private static final String SHA_256 = "SHA-256";
    /** JSON mapper used for the canonical representation. */
    private final ObjectMapper objectMapper;

    ReviewContentHashSupport(ObjectMapper mapper) {
        this.objectMapper = mapper;
    }

    /**
     * Computes the lowercase hexadecimal hash of the canonical version content.
     * Files are sorted by path and text uses LF line endings.
     * @param version content version to hash
     * @return lowercase hexadecimal SHA-256
     */
    String contentHash(ReviewContentVersionEntity version) {
        try {
            byte[] canonical = objectMapper.writeValueAsBytes(canonicalContent(version));
            return HexFormat.of().formatHex(MessageDigest.getInstance(SHA_256).digest(canonical));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("VPCR content cannot be canonicalized", exception);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private Map<String, Object> canonicalContent(ReviewContentVersionEntity version) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("title", normalize(version.getTitle()));
        content.put("statement", normalize(version.getStatement()));
        content.put("language", version.getLanguage());
        content.put("pr_number", version.getPrNumber());
        content.put("pr_title", normalize(version.getPrTitle()));
        content.put("pr_description", normalize(version.getPrDescription()));
        content.put("pr_author", normalize(version.getPrAuthor()));
        content.put("pr_state", version.getPrState());
        content.put("pr_head_branch", normalize(version.getPrHeadBranch()));
        content.put("pr_base_branch", normalize(version.getPrBaseBranch()));
        content.put("conventions", normalize(version.getConventions()));
        content.put("files", canonicalFiles(version.getFiles()));
        content.put("expected_findings", canonicalFindings(version));
        return content;
    }

    private List<Map<String, Object>> canonicalFindings(ReviewContentVersionEntity version) {
        return version.getExpectedFindings().stream().map(finding -> {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("title", normalize(finding.getTitle()));
            entry.put("severity", finding.getSeverity());
            entry.put("file_path", finding.getFilePath());
            entry.put("explanation", normalize(finding.getExplanation()));
            entry.put("anchors", finding.getAnchors().stream().map(anchor -> {
                Map<String, Object> value = new LinkedHashMap<>();
                value.put("side", anchor.getSide());
                value.put("start_line", anchor.getStartLine());
                value.put("end_line", anchor.getEndLine());
                value.put("diff_hash", anchor.getDiffHash());
                value.put("fingerprint", anchor.getFingerprint());
                value.put("stale", anchor.isStale());
                return value;
            }).toList());
            return entry;
        }).sorted(Comparator
                .comparing((Map<String, Object> value) -> value.get("file_path").toString())
                .thenComparing(value -> value.get("title").toString())
                .thenComparing(value -> value.get("severity").toString())
                .thenComparing(value -> value.get("anchors").toString())
                .thenComparing(value -> (String) value.get("explanation"),
                        Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
    }

    private List<Map<String, String>> canonicalFiles(List<ReviewContentFileEntity> files) {
        List<ReviewContentFileEntity> sorted = new ArrayList<>(files == null ? List.of() : files);
        sorted.sort(Comparator.comparing(ReviewContentFileEntity::getPath));
        return sorted.stream().map(file -> {
            Map<String, String> entry = new LinkedHashMap<>();
            entry.put("path", file.getPath());
            entry.put("original_content", normalize(file.getOriginalContent()));
            entry.put("modified_content", normalize(file.getModifiedContent()));
            return entry;
        }).toList();
    }

    private String normalize(String value) {
        return value == null ? null : value.replace("\r\n", "\n").replace('\r', '\n');
    }
}
