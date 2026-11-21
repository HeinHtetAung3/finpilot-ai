import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';

import type { ExceptionListParams } from '../../types/matching';
import { addExceptionNote, getException, listExceptions } from './exceptionApi';

export const exceptionKeys = {
  all: ['exceptions'] as const,
  list: (params: ExceptionListParams) => ['exceptions', 'list', params] as const,
  detail: (id: string) => ['exceptions', 'detail', id] as const,
};

export function useExceptions(params: ExceptionListParams) {
  return useQuery({
    queryKey: exceptionKeys.list(params),
    queryFn: ({ signal }) => listExceptions(params, signal),
    placeholderData: keepPreviousData,
  });
}

export function useException(id: string) {
  return useQuery({
    queryKey: exceptionKeys.detail(id),
    queryFn: ({ signal }) => getException(id, signal),
  });
}

/** A note changes the detail (timeline) and the note counts shown in lists. */
export function useAddExceptionNote(id: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (note: string) => addExceptionNote(id, note),
    onSuccess: (exception) => {
      queryClient.setQueryData(exceptionKeys.detail(id), exception);
      return queryClient.invalidateQueries({
        queryKey: exceptionKeys.all,
        predicate: (query) => query.queryKey[1] !== 'detail',
      });
    },
  });
}
