/** Less than this is a phone on its side, or a phone with the keyboard open. */
const SHORT = 500;

/**
 * A phone lays its keyboard over the page and does not make the page smaller. So this tells the styles
 * which part is free, and whether it is so little that only the text field and the messages fit.
 */
export function followViewport(win: Window): () => void {
  const view = win.visualViewport;
  const root = win.document.documentElement;
  if (!view) return () => undefined;
  const follow = () => {
    // Somebody who has zoomed in wants to see a part of the page, not a smaller page.
    const zoomed = view.scale > 1.01;
    if (zoomed) return;
    root.style.setProperty('--view-height', `${Math.round(view.height)}px`);
    root.style.setProperty('--view-top', `${Math.round(view.offsetTop)}px`);
    root.toggleAttribute('data-short', view.height < SHORT);
  };
  follow();
  view.addEventListener('resize', follow);
  view.addEventListener('scroll', follow);
  return () => {
    view.removeEventListener('resize', follow);
    view.removeEventListener('scroll', follow);
  };
}
