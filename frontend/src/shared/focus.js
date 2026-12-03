// Moves focus to the first field with an error, so keyboard and screen-reader users land on it.
// Mantine marks such fields with aria-invalid; the errors render after the current event, hence the next frame.
export function focusFirstInvalid(root = document) {
  requestAnimationFrame(() => {
    root.querySelector('[aria-invalid="true"]:not(:disabled)')?.focus();
  });
}

// Second argument of form.onSubmit: called when client-side validation fails.
export const focusFirstError = (_errors, _values, event) => focusFirstInvalid(event?.target ?? document);
