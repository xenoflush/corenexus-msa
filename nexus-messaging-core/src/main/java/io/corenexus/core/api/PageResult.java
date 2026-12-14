package io.corenexus.core.api;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/**
 * Standardized bounded pagination envelope across all CoreNexus MSA query APIs.
 */
public record PageResult<T>(
    List<T> items,
    int page,
    int size,
    long totalElements,
    int totalPages
) {

  public static final int DEFAULT_PAGE_SIZE = 20;
  public static final int MAX_PAGE_SIZE = 100;

  public static int normalizePage(int page) {
    return Math.max(0, page);
  }

  public static int normalizeSize(int size) {
    if (size <= 0) {
      return DEFAULT_PAGE_SIZE;
    }
    return Math.min(MAX_PAGE_SIZE, size);
  }

  public static PageRequest pageRequest(int page, int size) {
    return PageRequest.of(normalizePage(page), normalizeSize(size));
  }

  public static PageRequest pageRequest(int page, int size, Sort sort) {
    return PageRequest.of(normalizePage(page), normalizeSize(size), sort);
  }

  public static <T> PageResult<T> from(Page<T> springPage) {
    return new PageResult<>(
        springPage.getContent(),
        springPage.getNumber(),
        springPage.getSize(),
        springPage.getTotalElements(),
        springPage.getTotalPages()
    );
  }

  public static <S, T> PageResult<T> map(Page<S> springPage, Function<S, T> mapper) {
    List<T> mapped = springPage.getContent().stream().map(mapper).toList();
    return new PageResult<>(
        mapped,
        springPage.getNumber(),
        springPage.getSize(),
        springPage.getTotalElements(),
        springPage.getTotalPages()
    );
  }

  public static <T> PageResult<T> of(List<T> items, int page, int size, long totalElements) {
    int safeSize = normalizeSize(size);
    int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / safeSize);
    return new PageResult<>(items, normalizePage(page), safeSize, totalElements, totalPages);
  }
}
