import { useDelayedFlag } from "../lib/hooks";

export type SkeletonVariant = "home" | "list" | "detail" | "events" | "org" | "form" | "files";

function SkelRow({ icon = true }: { icon?: boolean }) {
  return (
    <div className="k-skel-row">
      {icon && <span className="k-skel k-skel-avatar" />}
      <div className="k-skel-col">
        <span className="k-skel k-skel-line" style={{ width: "62%" }} />
        <span className="k-skel k-skel-line" style={{ width: "40%", height: 10 }} />
      </div>
      <span className="k-skel k-skel-pill" />
    </div>
  );
}

/** Layout-matched skeleton placeholders sharing one shimmer gradient. */
export function KSkeleton({ variant = "list" }: { variant?: SkeletonVariant }) {
  if (variant === "home") {
    return (
      <div className="k-skel-wrap" aria-busy="true" aria-label="Loading workspace">
        <div className="k-skel-card">
          <span className="k-skel k-skel-line" style={{ width: "36%", height: 11 }} />
          <span className="k-skel k-skel-line" style={{ width: "68%", height: 22 }} />
          <span className="k-skel k-skel-line" style={{ width: "86%", height: 12 }} />
        </div>
        <div className="k-skel-grid-3">
          {Array.from({ length: 6 }, (_, i) => (
            <div key={i} className="k-skel-tile-card">
              <span className="k-skel k-skel-gem" />
              <span className="k-skel k-skel-line" style={{ width: "74%", height: 12 }} />
              <span className="k-skel k-skel-line" style={{ width: "54%", height: 10 }} />
            </div>
          ))}
        </div>
        <div className="k-skel-grid-2">
          {Array.from({ length: 4 }, (_, i) => (
            <div key={i} className="k-skel-metric">
              <span className="k-skel k-skel-line" style={{ width: "58%", height: 11 }} />
              <span className="k-skel k-skel-line" style={{ width: "36%", height: 24 }} />
              <span className="k-skel k-skel-line" style={{ width: "72%", height: 10 }} />
            </div>
          ))}
        </div>
      </div>
    );
  }

  if (variant === "detail" || variant === "org") {
    return (
      <div className="k-skel-wrap" aria-busy="true" aria-label="Loading details">
        {variant === "org" && <span className="k-skel k-skel-banner" />}
        <div className="k-skel-card">
          <div className="k-skel-row" style={{ padding: 0 }}>
            <span className="k-skel k-skel-avatar" style={{ width: 52, height: 52 }} />
            <div className="k-skel-col">
              <span className="k-skel k-skel-line" style={{ width: "64%", height: 16 }} />
              <span className="k-skel k-skel-line" style={{ width: "44%", height: 11 }} />
            </div>
          </div>
          <span className="k-skel k-skel-pill" style={{ width: 92 }} />
        </div>
        <div className="k-skel-card">
          <SkelRow icon={false} />
          <SkelRow icon={false} />
          <SkelRow icon={false} />
        </div>
      </div>
    );
  }

  if (variant === "events") {
    return (
      <div className="k-skel-wrap" aria-busy="true" aria-label="Loading activities">
        {Array.from({ length: 3 }, (_, i) => (
          <div key={i} className="k-skel-card">
            <div className="k-skel-row" style={{ padding: 0 }}>
              <span className="k-skel k-skel-date" />
              <div className="k-skel-col">
                <span className="k-skel k-skel-line" style={{ width: "70%", height: 15 }} />
                <span className="k-skel k-skel-line" style={{ width: "48%", height: 11 }} />
              </div>
              <span className="k-skel k-skel-pill" />
            </div>
            <span className="k-skel k-skel-line" style={{ width: "92%", height: 11 }} />
          </div>
        ))}
      </div>
    );
  }

  if (variant === "form") {
    return (
      <div className="k-skel-wrap" aria-busy="true" aria-label="Loading form">
        <div className="k-skel-card">
          <span className="k-skel k-skel-line" style={{ width: "38%", height: 12 }} />
          <span className="k-skel k-skel-input" />
          <span className="k-skel k-skel-line" style={{ width: "32%", height: 12 }} />
          <span className="k-skel k-skel-input" style={{ height: 82 }} />
        </div>
        <div className="k-skel-card">
          <SkelRow />
          <SkelRow />
        </div>
      </div>
    );
  }

  if (variant === "files") {
    return (
      <div className="k-skel-wrap" aria-busy="true" aria-label="Loading files">
        <span className="k-skel k-skel-search" />
        <div className="k-skel-card">
          <SkelRow />
          <SkelRow />
          <SkelRow />
          <SkelRow />
        </div>
      </div>
    );
  }

  return (
    <div className="k-skel-wrap" aria-busy="true" aria-label="Loading items">
      <span className="k-skel k-skel-search" />
      <div className="k-skel-chips">
        <span className="k-skel k-skel-pill" style={{ width: 64, height: 32 }} />
        <span className="k-skel k-skel-pill" style={{ width: 84, height: 32 }} />
        <span className="k-skel k-skel-pill" style={{ width: 74, height: 32 }} />
      </div>
      <div className="k-skel-card">
        <SkelRow />
        <SkelRow />
        <SkelRow />
        <SkelRow />
      </div>
    </div>
  );
}

/**
 * Shows a layout-matched skeleton ONLY when [loading] exceeds [delayMs] (default 200ms).
 * Fast or cached loads render nothing during the quiet window so skeletons never flash.
 */
export function SmartSkeleton({
  loading,
  variant = "list",
  delayMs = 200,
}: {
  loading: boolean;
  variant?: SkeletonVariant;
  delayMs?: number;
}) {
  const show = useDelayedFlag(loading, delayMs);
  if (!loading) return null;
  if (!show) return <div className="k-skel-spacer" aria-hidden="true" />;
  return <KSkeleton variant={variant} />;
}
