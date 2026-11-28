import { Link } from 'react-router';

export function NotFoundPage() {
  return (
    <div className="py-16 text-center">
      <h1 className="text-2xl font-bold text-slate-900">Page not found</h1>
      <p className="mt-2 text-slate-600">This page does not exist in the demo yet.</p>
      <Link to="/" className="mt-6 inline-block font-medium text-brand-700 hover:underline">
        Back to the start page
      </Link>
    </div>
  );
}
