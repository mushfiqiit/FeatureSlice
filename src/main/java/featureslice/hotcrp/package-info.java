/**
 * HotCRP target support: pinned descriptor, read-only checkout verification, fetching, and the
 * bundled demonstration features (initially {@code csv_parser}).
 *
 * <p>Nothing in this package writes inside the original checkout except {@link HotcrpCheckout#fetch},
 * which only creates a missing checkout, or moves a pristine one to the pinned commit when asked to.
 */
package featureslice.hotcrp;
