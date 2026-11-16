package com.finpilot.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URL;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.core.type.filter.TypeFilter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.Repository;
import org.springframework.util.ClassUtils;

/**
 * Fails the build when production code could bypass workspace isolation:
 * <ol>
 *   <li>a workspace-owned repository exposes {@code findById}/{@code findAll}/... (or extends JpaRepository);</li>
 *   <li>an API record has a {@code workspaceId} component.</li>
 * </ol>
 * Only production classes ({@code target/classes}) are checked; the fixtures below prove the rules catch violations.
 */
class WorkspaceIsolationArchitectureTest {

    private static final String BASE_PACKAGE = "com.finpilot";

    @Test
    void workspaceOwnedRepositoriesExposeOnlyScopedAccess() {
        List<Class<?>> repositories = productionTypes(new AssignableTypeFilter(Repository.class));

        assertThat(repositories).as("repositories found by the scan")
                .extracting(Class::getSimpleName)
                .contains("DemoActorRepository", "DemoSessionRepository", "DemoWorkspaceRepository");
        assertThat(repositories).flatExtracting(WorkspaceIsolationRules::unscopedRepositoryAccess).isEmpty();
    }

    @Test
    void apiContractsNeverContainAWorkspaceId() {
        TypeFilter inApiPackage = (reader, factory) -> reader.getClassMetadata().getClassName().contains(".api.");
        List<Class<?>> apiTypes = productionTypes(inApiPackage);

        assertThat(apiTypes).extracting(Class::getSimpleName).contains("SessionResponse", "SwitchActorRequest");
        assertThat(apiTypes).flatExtracting(WorkspaceIsolationRules::workspaceIdInApiContract).isEmpty();
    }

    @Test
    void rulesDetectViolations() {
        assertThat(WorkspaceIsolationRules.unscopedRepositoryAccess(LeakyJpaRepository.class))
                .anySatisfy(v -> assertThat(v).contains("extends CrudRepository"))
                .anySatisfy(v -> assertThat(v).contains("findById"));
        assertThat(WorkspaceIsolationRules.unscopedRepositoryAccess(LeakyMinimalRepository.class))
                .singleElement().satisfies(v -> assertThat(v).contains("findAll"));
        assertThat(WorkspaceIsolationRules.unscopedRepositoryAccess(SneakyDerivedQueryRepository.class))
                .hasSize(2)
                .anySatisfy(v -> assertThat(v).contains("findOneById"))
                .anySatisfy(v -> assertThat(v).contains("countByStatus"));
        assertThat(WorkspaceIsolationRules.unscopedRepositoryAccess(ScopedRepository.class)).isEmpty();
        assertThat(WorkspaceIsolationRules.workspaceIdInApiContract(LeakyRequest.class))
                .singleElement().satisfies(v -> assertThat(v).contains("workspaceId"));
    }

    // --- fixtures (test code only; never scanned as production code) ---

    static class OwnedEntity {
        UUID id;
        UUID workspaceId;
    }

    interface LeakyJpaRepository extends JpaRepository<OwnedEntity, UUID> {
    }

    interface LeakyMinimalRepository extends Repository<OwnedEntity, UUID> {
        List<OwnedEntity> findAll();
    }

    interface SneakyDerivedQueryRepository extends Repository<OwnedEntity, UUID> {
        OwnedEntity findOneById(UUID id);

        long countByStatus(String status);
    }

    interface ScopedRepository extends Repository<OwnedEntity, UUID> {
        OwnedEntity findByWorkspaceIdAndId(UUID workspaceId, UUID id);

        long countByWorkspaceIdAndStatus(UUID workspaceId, String status);

        OwnedEntity save(OwnedEntity entity);
    }

    record LeakyRequest(UUID workspaceId, String name) {
    }

    // --- scanning ---

    private static List<Class<?>> productionTypes(TypeFilter filter) {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
                return true; // include interfaces and records, not only concrete components
            }
        };
        scanner.addIncludeFilter(filter);
        return scanner.findCandidateComponents(BASE_PACKAGE).stream()
                .<Class<?>>map(definition -> ClassUtils.resolveClassName(definition.getBeanClassName(), null))
                .filter(WorkspaceIsolationArchitectureTest::isProductionClass)
                .toList();
    }

    private static boolean isProductionClass(Class<?> type) {
        URL location = type.getProtectionDomain().getCodeSource().getLocation();
        return !location.getPath().contains("test-classes");
    }
}
