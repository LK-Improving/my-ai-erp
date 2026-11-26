import type { SVGProps } from 'react';

export default function AssistantIcon({
  className,
  size = '1em',
}: Pick<SVGProps<SVGSVGElement>, 'className'> & { size?: number | string }) {
  return (
    <svg
      className={className}
      width={size}
      height={size}
      viewBox="0 0 24 24"
      aria-hidden="true"
      focusable="false"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.65"
      strokeLinecap="round"
      strokeLinejoin="round"
      style={{ display: 'inline-block', verticalAlign: '-0.125em' }}
    >
      <path d="M12 3v3M8 6h8a4 4 0 0 1 4 4v6a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3v-6a4 4 0 0 1 4-4zm0 6h.01m7.99 0h.01M9 16h6" />
    </svg>
  );
}
