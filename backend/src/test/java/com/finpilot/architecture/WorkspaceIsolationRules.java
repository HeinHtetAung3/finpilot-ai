package com.finpilot.architecture;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.core.ResolvableType;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.ListCrudRepository;
import org.springframework.data.repository.ListPagingAndSortingRepository;
import org.springframework.data.repository.PagingAndSortingRepository;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.QueryByExampleExecutor;

/**
 * Architecture rules that keep demo workspaces isolated (docs/security-design.md §5). Pure reflection, no extra
 * library. The rule functions return violations instead of throwing, so tests can prove they detect bad code.
 */
final class WorkspaceIsolationRules {

    /** Generic interfaces that would hand out unscoped {@code findById}/{@code findAll}/{@code deleteById}. */
    private static final List<Class<?>> UNSCOPED_BASES = List.of(CrudRepository.class, ListCrudRepository.class,
            PagingAndSortingRepository.class, ListPagingAndSortingRepository.class, QueryByExampleExecutor.class);

    private static final Set<String> UNSCOPED_METHOD_NAMES = Set.of("findById", "findAll", "findAllById",
            "existsById", "count", "deleteById", "delete", "deleteAll", "deleteAllById", "getReferenceById");

    /** Spring Data derived-query prefixes (find…By, get…By, read…By, query…By, count…By, exists…By, delete…By...). */
    private static final Pattern DERIVED_QUERY =
            Pattern.compile("^(find|get|read|query|search|stream|count|exists|delete|remove)\\w*By");

    private WorkspaceIsolationRules() {
    }

    /**
     * Rule 1: a repository for an entity that has a {@code workspaceId} field must not expose any lookup or delete
     * that skips the workspace filter.
     */
    static List<String> unscopedRepositoryAccess(Class<?> repository) {
        Class<?> entity = ResolvableType.forClass(repository).as(Repository.class).resolveGeneric(0);
        if (entity == null || !hasWorkspaceIdField(entity)) {
            return List.of(); // tenant root (demo_workspaces) or not an entity repository
        }
        List<String> violations = new ArrayList<>();
        for (Class<?> base : UNSCOPED_BASES) {
            if (base.isAssignableFrom(repository)) {
                violations.add(repository.getName() + " extends " + base.getSimpleName()
                        + ", which exposes unscoped finders; extend Repository and declare ...ByWorkspaceId... methods");
            }
        }
        for (Method method : repository.getMethods()) {
            String name = method.getName();
            boolean inherited = UNSCOPED_METHOD_NAMES.contains(name);
            // Any derived query (findOneById, getById, countByStatus, deleteByActorKey, ...) must filter by workspace.
            boolean derivedQuery = DERIVED_QUERY.matcher(name).lookingAt();
            if (inherited || (derivedQuery && !name.contains("WorkspaceId"))) {
                violations.add(repository.getName() + "." + name
                        + " is not scoped by workspace; use ...ByWorkspaceIdAnd... instead");
            }
        }
        return violations;
    }

    /** Rule 2: API request/response records never carry a workspace id — it comes only from the session. */
    static List<String> workspaceIdInApiContract(Class<?> apiType) {
        if (!apiType.isRecord()) {
            return List.of();
        }
        return Arrays.stream(apiType.getRecordComponents())
                .map(RecordComponent::getName)
                .filter(name -> name.equalsIgnoreCase("workspaceId"))
                .map(name -> apiType.getName() + " exposes '" + name + "'; the workspace must come from the session")
                .toList();
    }

    private static boolean hasWorkspaceIdField(Class<?> type) {
        for (Class<?> current = type; current != null && current != Object.class;
                current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (field.getName().equals("workspaceId")) {
                    return true;
                }
            }
        }
        return false;
    }
}
