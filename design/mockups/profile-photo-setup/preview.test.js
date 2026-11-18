/* Run by opening index.html?test in a browser. No network or account access. */
if (new URLSearchParams(location.search).has('test')) {
  (async () => {
    const results = [];
    const report = document.createElement('pre');
    report.id = 'test-results'; report.dataset.status = 'running';
    document.body.append(report);
    function check(condition, label) {
      if (!condition) throw new Error(label);
      results.push(label);
      report.textContent = results.join('\n');
    }
    const settle = () => new Promise(resolve => setTimeout(resolve, 50));
    try {
      check(state.photo === null && $('photo').hidden, 'Default avatar is the initial state');
      check(!fileError({ type: 'image/jpeg', size: 20 }), 'JPEG is supported');
      check(Boolean(fileError({ type: 'image/svg+xml', size: 20 })), 'Unsupported file is rejected');
      check(Boolean(fileError({ type: 'image/png', size: 11 * 1024 * 1024 })), 'Oversized file is rejected');
      check(Boolean(fileError({ type: 'image/png', size: 0 })), 'Empty file is rejected');
      const sample = 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/l9sAAAAASUVORK5CYII=';
      const bytes = Uint8Array.from(atob(sample.split(',')[1]), character => character.charCodeAt(0));
      const file = new File([bytes], 'fixture.png', { type: 'image/png' });
      document.querySelector('[name="firstName"]').value = 'Preview student';
      await selectPhoto(file);
      check(photoDialog.open && state.photo === null, 'Selection previews before committing');
      photoDialog.close(); await settle();
      check(state.candidate === null && state.photo === null, 'Cancel leaves the default avatar');
      await selectPhoto(file); $('use-photo').click(); await settle();
      check(Boolean(state.photo) && !$('photo').hidden && !$('remove').hidden, 'Use photo shows preview and remove action');
      check(getComputedStyle($('photo').previousElementSibling).display === 'none', 'Selected photo fully replaces the placeholder');
      const previous = state.photo;
      await selectPhoto(new File(['invalid'], 'broken.jpg', { type: 'image/jpeg' }));
      check(!$('photo-error').hidden && state.photo === previous, 'Unreadable replacement retains the previous photo');
      await selectPhoto(undefined);
      check(state.photo === previous, 'Picker cancellation preserves selection');
      await selectPhoto(file); photoDialog.close(); await settle();
      check(state.photo === previous, 'Cancelling replacement preserves previous photo');
      await selectPhoto(file);
      await selectPhoto(new File(['unsupported'], 'bad.svg', { type: 'image/svg+xml' }));
      check(photoDialog.open && !$('dialog-error').hidden, 'Replacement errors are visible inside the open dialog');
      photoDialog.close(); await settle();
      $('remove').click();
      check(state.photo === null && $('remove').hidden, 'Remove restores the default avatar');
      const pendingPhoto = selectPhoto(file); removePhoto(); await pendingPhoto;
      check(state.photo === null && !photoDialog.open && !$('choose').disabled, 'Removing during image loading cannot restore a stale photo');
      check(document.querySelector('[name="firstName"]').value === 'Preview student', 'Photo changes preserve student details');
      check(!$('continue').disabled, 'No photo does not disable Continue');
      check(!$('student-form').checkValidity(), 'Required student details still block continuation');
      document.querySelector('[data-state="error"]').click();
      $('without-photo').click();
      check(!errorDialog.open && state.photo === null, 'Failure recovery clears photo and closes the dialog');
      document.querySelector('[data-state="error"]').click(); $('retry').click();
      check($('retry').disabled && $('without-photo').disabled, 'Retry blocks repeated submissions');
      await new Promise(resolve => setTimeout(resolve, 650));
      check(!errorDialog.open && !state.busy && Boolean(state.photo), 'Simulated retry restores selected photo');
      check(document.documentElement.scrollWidth <= innerWidth, 'Page has no horizontal overflow');
      report.dataset.status = 'passed';
      report.textContent = `${results.length} checks passed\n` + results.join('\n');
    } catch (error) {
      report.dataset.status = 'failed';
      report.textContent = error.stack;
    }
  })();
}
