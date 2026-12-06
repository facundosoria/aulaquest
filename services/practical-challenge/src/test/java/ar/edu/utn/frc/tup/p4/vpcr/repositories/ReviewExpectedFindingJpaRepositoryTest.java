package ar.edu.utn.frc.tup.p4.vpcr.repositories;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingAnchorEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.flyway.enabled=false"})
class ReviewExpectedFindingJpaRepositoryTest {

    @Autowired
    private ReviewChallengeJpaRepository challengeRepository;

    @Autowired
    private ReviewContentVersionJpaRepository versionRepository;

    @Autowired
    private ReviewExpectedFindingJpaRepository findingRepository;

    @Test
    void persistsExpectedFindingAndAnchorWithFullD36Identities() {
        ReviewChallengeEntity challenge = challengeRepository.saveAndFlush(ReviewChallengeEntity.builder()
                .challengeId("challenge-101")
                .title("VPCR Challenge")
                .description("Description")
                .diff("[]")
                .status("DRAFT")
                .versionNumber(1)
                .build());

        ReviewContentVersionEntity version = versionRepository.saveAndFlush(ReviewContentVersionEntity.builder()
                .content(challenge)
                .versionNumber(1)
                .status("DRAFT")
                .title("Version 1")
                .statement("Statement")
                .language("JAVA")
                .prNumber(42)
                .prTitle("PR Title")
                .prDescription("PR Description")
                .prAuthor("author")
                .prState("OPEN")
                .prHeadBranch("feature")
                .prBaseBranch("main")
                .build());

        String d36DiffHash = "vpcr-diff-v1:sha256:e60dda1005cc2a8691574b1faca6e7ad6013f066fd80b68abc7f9757c0291c6a";
        String d36Fingerprint = "vpcr-anchor-v1:sha256:53233a3813d7e45281ab5e6e6434d6209277027cd011d242f593eb77ffb39e17";

        assertEquals(84, d36DiffHash.length());
        assertEquals(86, d36Fingerprint.length());

        ReviewExpectedFindingEntity finding = ReviewExpectedFindingEntity.builder()
                .version(version)
                .title("Null check missing")
                .severity("BLOCKER")
                .filePath("src/main/java/App.java")
                .explanation("Needs null check")
                .build();

        ReviewExpectedFindingAnchorEntity anchor = ReviewExpectedFindingAnchorEntity.builder()
                .finding(finding)
                .position(0)
                .side("NEW")
                .startLine(10)
                .endLine(12)
                .diffHash(d36DiffHash)
                .fingerprint(d36Fingerprint)
                .stale(false)
                .build();

        finding.setAnchors(List.of(anchor));

        ReviewExpectedFindingEntity saved = findingRepository.saveAndFlush(finding);
        assertNotNull(saved.getId());

        ReviewExpectedFindingEntity loaded = findingRepository.findById(saved.getId()).orElseThrow();
        assertEquals(1, loaded.getAnchors().size());

        ReviewExpectedFindingAnchorEntity loadedAnchor = loaded.getAnchors().getFirst();
        assertEquals(d36DiffHash, loadedAnchor.getDiffHash());
        assertEquals(84, loadedAnchor.getDiffHash().length());
        assertEquals(d36Fingerprint, loadedAnchor.getFingerprint());
        assertEquals(86, loadedAnchor.getFingerprint().length());
    }

    @Test
    void persistsMultipleAnchorsAndMaintainsPositionOrder() {
        ReviewChallengeEntity challenge = challengeRepository.saveAndFlush(ReviewChallengeEntity.builder()
                .challengeId("challenge-102")
                .title("VPCR Challenge 2")
                .description("Description")
                .diff("[]")
                .status("DRAFT")
                .versionNumber(1)
                .build());

        ReviewContentVersionEntity version = versionRepository.saveAndFlush(ReviewContentVersionEntity.builder()
                .content(challenge)
                .versionNumber(1)
                .status("DRAFT")
                .title("Version 1")
                .statement("Statement")
                .language("JAVA")
                .prNumber(43)
                .prTitle("PR Title")
                .prDescription("PR Description")
                .prAuthor("author")
                .prState("OPEN")
                .prHeadBranch("feature")
                .prBaseBranch("main")
                .build());

        String d36DiffHash = "vpcr-diff-v1:sha256:e60dda1005cc2a8691574b1faca6e7ad6013f066fd80b68abc7f9757c0291c6a";
        String d36Fingerprint1 = "vpcr-anchor-v1:sha256:53233a3813d7e45281ab5e6e6434d6209277027cd011d242f593eb77ffb39e17";
        String d36Fingerprint2 = "vpcr-anchor-v1:sha256:e71780a509f394d94cbe926d50623c07735f8ad3dd6f85af281722d6dc2b0f7e";

        ReviewExpectedFindingEntity finding = ReviewExpectedFindingEntity.builder()
                .version(version)
                .title("Two anchors")
                .severity("MAJOR")
                .filePath("src/main/java/App.java")
                .explanation("Explanation")
                .build();

        ReviewExpectedFindingAnchorEntity anchor1 = ReviewExpectedFindingAnchorEntity.builder()
                .finding(finding)
                .position(0)
                .side("NEW")
                .startLine(1)
                .endLine(2)
                .diffHash(d36DiffHash)
                .fingerprint(d36Fingerprint1)
                .stale(false)
                .build();

        ReviewExpectedFindingAnchorEntity anchor2 = ReviewExpectedFindingAnchorEntity.builder()
                .finding(finding)
                .position(1)
                .side("OLD")
                .startLine(5)
                .endLine(6)
                .diffHash(d36DiffHash)
                .fingerprint(d36Fingerprint2)
                .stale(false)
                .build();

        finding.setAnchors(List.of(anchor1, anchor2));

        ReviewExpectedFindingEntity saved = findingRepository.saveAndFlush(finding);
        ReviewExpectedFindingEntity loaded = findingRepository.findById(saved.getId()).orElseThrow();

        assertEquals(2, loaded.getAnchors().size());
        assertEquals(0, loaded.getAnchors().get(0).getPosition());
        assertEquals(d36Fingerprint1, loaded.getAnchors().get(0).getFingerprint());
        assertEquals(1, loaded.getAnchors().get(1).getPosition());
        assertEquals(d36Fingerprint2, loaded.getAnchors().get(1).getFingerprint());
    }
}
