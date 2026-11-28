import type { ReactNode } from 'react';

import { Breadcrumbs, type Crumb } from './Breadcrumbs';

/** The top of every page: where you are, its one `h1`, what the page is for and its main actions. */
export function PageHeader({
  title,
  description,
  actions,
  breadcrumbs,
}: {
  title: ReactNode;
  description?: ReactNode;
  actions?: ReactNode;
  breadcrumbs?: Crumb[];
}) {
  return (
    <div className="space-y-3">
      {breadcrumbs && breadcrumbs.length > 0 && <Breadcrumbs items={breadcrumbs} />}
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="min-w-0">
          <h1 className="text-2xl font-semibold tracking-tight text-ink lg:text-[28px] lg:leading-9">
            {title}
          </h1>
          {description && (
            <div className="mt-1 max-w-3xl text-sm text-ink-muted">{description}</div>
          )}
        </div>
        {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
      </div>
    </div>
  );
}
