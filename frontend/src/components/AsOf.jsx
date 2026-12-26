/**
 * How old a figure is, next to the figure.
 *
 * <p>Shown only when it is not current. A date on every number would be noise, and noise is how a
 * date stops being read — which would defeat the point of having one at all.
 */
export default function AsOf({ stamp }) {
  if (!stamp) return null;
  return <span className="as-of">{stamp}</span>;
}
