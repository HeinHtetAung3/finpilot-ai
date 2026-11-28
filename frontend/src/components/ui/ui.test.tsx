import { act, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { FileText } from 'lucide-react';
import { useState } from 'react';
import { MemoryRouter } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';

import {
  ActivityTimeline,
  ConfirmProvider,
  CurrencyDisplay,
  DataTable,
  DateDisplay,
  PageHeader,
  Pagination,
  SearchInput,
  StatCard,
  TableSkeleton,
  ToastProvider,
  useConfirm,
  useToast,
} from '.';

afterEach(() => {
  vi.useRealTimers();
});

function ConfirmHarness({ onAnswer }: { onAnswer: (answer: boolean) => void }) {
  const confirm = useConfirm();
  return (
    <button
      type="button"
      onClick={async () =>
        onAnswer(
          await confirm({
            title: 'Discard draft AP-000008?',
            message: 'This deletes the draft and its lines.',
            confirmLabel: 'Discard draft',
            tone: 'danger',
          }),
        )
      }
    >
      Discard
    </button>
  );
}

const renderConfirm = (onAnswer: (answer: boolean) => void) =>
  render(
    <ConfirmProvider>
      <ConfirmHarness onAnswer={onAnswer} />
    </ConfirmProvider>,
  );

describe('ConfirmDialog', () => {
  it('asks with the action named, starts on Cancel and answers yes', async () => {
    const onAnswer = vi.fn();
    renderConfirm(onAnswer);

    await userEvent.click(screen.getByRole('button', { name: 'Discard' }));
    const dialog = screen.getByRole('alertdialog', { name: 'Discard draft AP-000008?' });
    expect(dialog).toHaveAccessibleDescription('This deletes the draft and its lines.');
    expect(within(dialog).getByRole('button', { name: 'Cancel' })).toHaveFocus();

    await userEvent.click(within(dialog).getByRole('button', { name: 'Discard draft' }));
    expect(onAnswer).toHaveBeenCalledWith(true);
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    // Focus goes back to the control that asked.
    expect(screen.getByRole('button', { name: 'Discard' })).toHaveFocus();
  });

  it('cancels with Escape and keeps Tab inside the dialog', async () => {
    const onAnswer = vi.fn();
    renderConfirm(onAnswer);
    await userEvent.click(screen.getByRole('button', { name: 'Discard' }));

    const dialog = screen.getByRole('alertdialog');
    await userEvent.tab();
    expect(within(dialog).getByRole('button', { name: 'Discard draft' })).toHaveFocus();
    await userEvent.tab();
    expect(within(dialog).getByRole('button', { name: 'Cancel' })).toHaveFocus();

    await userEvent.keyboard('{Escape}');
    expect(onAnswer).toHaveBeenCalledWith(false);
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
  });

  it('makes the rest of the page inert while open', async () => {
    const { container } = renderConfirm(vi.fn());
    await userEvent.click(screen.getByRole('button', { name: 'Discard' }));
    expect(container).toHaveAttribute('inert');

    await userEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(container).not.toHaveAttribute('inert');
  });
});

function ToastHarness() {
  const toast = useToast();
  return (
    <>
      <button type="button" onClick={() => toast.success('Supplier saved')}>
        Save
      </button>
      <button type="button" onClick={() => toast.error('Could not save')}>
        Fail
      </button>
    </>
  );
}

describe('Toasts', () => {
  it('announces successes politely and errors assertively, and can be dismissed', async () => {
    render(
      <ToastProvider>
        <ToastHarness />
      </ToastProvider>,
    );
    const region = screen.getByRole('region', { name: 'Notifications' });

    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await userEvent.click(screen.getByRole('button', { name: 'Fail' }));
    expect(within(region).getByText('Supplier saved').closest('[aria-live]')).toHaveAttribute(
      'aria-live',
      'polite',
    );
    expect(within(region).getByText('Could not save').closest('[aria-live]')).toHaveAttribute(
      'aria-live',
      'assertive',
    );

    await userEvent.click(
      within(region).getAllByRole('button', { name: 'Dismiss notification' })[0],
    );
    expect(within(region).queryByText('Supplier saved')).not.toBeInTheDocument();
  });

  it('closes on its own after a few seconds', () => {
    vi.useFakeTimers();
    render(
      <ToastProvider>
        <ToastHarness />
      </ToastProvider>,
    );
    act(() => screen.getByRole('button', { name: 'Save' }).click());
    expect(screen.getByText('Supplier saved')).toBeInTheDocument();
    act(() => vi.advanceTimersByTime(6000));
    expect(screen.queryByText('Supplier saved')).not.toBeInTheDocument();
  });
});

describe('Pagination', () => {
  const pageOf = (number: number, totalPages: number, totalElements: number) => ({
    number,
    size: 20,
    totalPages,
    totalElements,
  });

  it('says how many there are and pages forward and back', async () => {
    function Harness() {
      const [n, setN] = useState(0);
      return <Pagination page={pageOf(n, 2, 25)} noun="supplier" onPage={setN} />;
    }
    render(<Harness />);

    const nav = screen.getByRole('navigation', { name: 'Pagination' });
    expect(nav).toHaveTextContent('25 suppliers · page 1 of 2');
    expect(screen.getByRole('button', { name: 'Previous' })).toBeDisabled();
    await userEvent.click(screen.getByRole('button', { name: 'Next' }));
    expect(nav).toHaveTextContent('page 2 of 2');
    expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled();
  });

  it('uses the singular for one and a given plural', () => {
    const { rerender } = render(
      <Pagination page={pageOf(0, 1, 1)} noun="purchase order" onPage={vi.fn()} />,
    );
    expect(screen.getByRole('navigation')).toHaveTextContent('1 purchase order · page 1 of 1');
    rerender(<Pagination page={pageOf(0, 0, 0)} noun="entry" plural="entries" onPage={vi.fn()} />);
    expect(screen.getByRole('navigation')).toHaveTextContent('0 entries · page 1 of 1');
  });

  it('hides itself without a noun when everything fits on one page', () => {
    render(<Pagination page={pageOf(0, 1, 3)} onPage={vi.fn()} />);
    expect(screen.queryByRole('navigation')).not.toBeInTheDocument();
  });
});

describe('DataTable', () => {
  const rows = [
    { id: '1', name: 'Northwind', total: '10.00' },
    { id: '2', name: 'Bluepeak', total: '583.20' },
  ];
  const columns = [
    { key: 'name', header: 'Supplier', cell: (r: (typeof rows)[number]) => r.name },
    {
      key: 'total',
      header: 'Total',
      numeric: true,
      cell: (r: (typeof rows)[number]) => <CurrencyDisplay amount={r.total} currency="USD" />,
    },
  ];

  it('renders a captioned table whose cells carry their column name for phones', () => {
    render(<DataTable caption="Suppliers" columns={columns} rows={rows} rowKey={(r) => r.id} />);
    const table = screen.getByRole('table', { name: 'Suppliers' });
    expect(
      within(table)
        .getAllByRole('columnheader')
        .map((h) => h.textContent),
    ).toEqual(['Supplier', 'Total']);
    const cell = within(table).getByText('$583.20').closest('td');
    expect(cell).toHaveAttribute('data-label', 'Total');
    expect(cell).toHaveClass('text-right');
  });

  it('shows the empty state instead of an empty table', () => {
    render(
      <DataTable
        caption="Suppliers"
        columns={columns}
        rows={[]}
        rowKey={(r) => r.id}
        empty={<p>No suppliers yet.</p>}
      />,
    );
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    expect(screen.getByText('No suppliers yet.')).toBeInTheDocument();
  });
});

describe('PageHeader and StatCard', () => {
  it('has one level-1 heading and breadcrumbs ending at the current page', () => {
    render(
      <MemoryRouter>
        <PageHeader
          title="AP-000002"
          description="Invoice detail"
          breadcrumbs={[{ label: 'Invoices', to: '/app/invoices' }, { label: 'AP-000002' }]}
        />
      </MemoryRouter>,
    );
    expect(screen.getByRole('heading', { level: 1, name: 'AP-000002' })).toBeInTheDocument();
    const crumbs = screen.getByRole('navigation', { name: 'Breadcrumb' });
    expect(within(crumbs).getByRole('link', { name: 'Invoices' })).toHaveAttribute(
      'href',
      '/app/invoices',
    );
    expect(within(crumbs).getByText('AP-000002')).toHaveAttribute('aria-current', 'page');
  });

  it('makes the whole card a link named by its label and figure', () => {
    render(
      <MemoryRouter>
        <StatCard label="Invoices" value={7} icon={FileText} to="/app/invoices" />
      </MemoryRouter>,
    );
    expect(screen.getByRole('link', { name: 'Invoices7' })).toHaveAttribute(
      'href',
      '/app/invoices',
    );
  });
});

describe('small displays', () => {
  it('formats money, dates and loading placeholders', () => {
    render(
      <>
        <CurrencyDisplay amount="2142.00" currency="EUR" />
        <DateDisplay value="2026-03-01" mode="date" />
        <TableSkeleton label="Loading suppliers…" />
        <SearchInput label="Search suppliers" placeholder="Name or code" />
      </>,
    );
    expect(screen.getByText('€2,142.00')).toBeInTheDocument();
    expect(screen.getByText('Mar 1, 2026')).toHaveAttribute('dateTime', '2026-03-01');
    expect(screen.getByRole('status')).toHaveTextContent('Loading suppliers…');
    expect(screen.getByRole('searchbox', { name: 'Search suppliers' })).toBeInTheDocument();
  });

  it('lists activity in order with who and when', () => {
    vi.useFakeTimers({ now: new Date('2026-11-28T12:00:00Z') });
    render(
      <ActivityTimeline
        label="Recent activity"
        items={[
          { id: 'a', title: 'Invoice approved', actor: 'Sam Rivera', at: '2026-11-28T11:55:00Z' },
          { id: 'b', title: 'Invoice submitted', actor: 'Jordan Lee', at: '2026-11-28T09:00:00Z' },
        ]}
      />,
    );
    const items = within(screen.getByRole('list', { name: 'Recent activity' })).getAllByRole(
      'listitem',
    );
    expect(items.map((i) => i.textContent)).toEqual([
      'Invoice approvedSam Rivera · 5 min ago',
      'Invoice submittedJordan Lee · 3 h ago',
    ]);
  });
});
