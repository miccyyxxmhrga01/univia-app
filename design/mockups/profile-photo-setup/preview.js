'use strict';
const $ = id => document.getElementById(id);
const samplePhoto = '../../../app/src/main/res/drawable-nodpi/profile_campus.png';
const state = { photo: null, candidate: null, revision: 0, busy: false };
const photoDialog = $('photo-dialog');
const errorDialog = $('error-dialog');

function release(url) { if (url?.startsWith('blob:')) URL.revokeObjectURL(url); }
function feedback(text) { $('review-feedback').textContent = text; }
function clearError() {
  ['photo-error', 'dialog-error'].forEach(id => { $(id).hidden = true; $(id).textContent = ''; });
}
function markState(name) {
  document.querySelectorAll('[data-state]').forEach(button => button.setAttribute('aria-pressed', String(button.dataset.state === name)));
}
function renderPhoto() {
  const selected = Boolean(state.photo);
  $('photo').hidden = !selected;
  $('photo').previousElementSibling.toggleAttribute('hidden', selected);
  if (selected) $('photo').src = state.photo;
  else $('photo').removeAttribute('src');
  $('choose-label').textContent = selected ? 'Change photo' : 'Add photo';
  $('avatar-button').setAttribute('aria-label', selected ? 'Change profile photo' : 'Add profile photo');
  $('photo-help').textContent = selected ? 'A little more you. Looking good.' : 'Let your campus get to know you.';
  $('remove').hidden = !selected;
  markState(selected ? 'selected' : 'empty');
}
function removePhoto() {
  state.revision++;
  $('choose').disabled = false;
  release(state.photo); state.photo = null;
  clearError(); renderPhoto();
  $('photo-status').textContent = 'Photo removed. The default avatar will be used.';
  $('choose').focus();
}
function fileError(file) {
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) return 'Choose a JPG, PNG, or WebP photo.';
  if (!file.size || file.size > 10 * 1024 * 1024) return 'Choose a photo smaller than 10 MB.';
  return null;
}
function reportPhotoError(message) {
  const target = photoDialog.open ? $('dialog-error') : $('photo-error');
  target.textContent = message;
  target.hidden = false;
  target.scrollIntoView({ block: 'nearest' });
}
async function selectPhoto(file) {
  if (!file) return;
  const revision = ++state.revision;
  const error = fileError(file);
  if (error) { $('choose').disabled = false; reportPhotoError(error); return; }
  const url = URL.createObjectURL(file);
  $('choose').disabled = true;
  $('photo-status').textContent = 'Preparing photo preview.';
  try {
    const image = new Image(); image.src = url;
    await image.decode();
    if (revision !== state.revision) { release(url); return; }
    clearError(); release(state.candidate); state.candidate = url;
    $('candidate').src = url;
    if (!photoDialog.open) photoDialog.showModal();
  } catch {
    release(url);
    if (revision === state.revision) reportPhotoError('This photo couldn’t be opened. Try another image.');
  } finally {
    $('choose').disabled = false;
  }
}
function choosePhoto() { $('file').value = ''; $('file').click(); }
$('choose').addEventListener('click', choosePhoto);
$('avatar-button').addEventListener('click', choosePhoto);
$('choose-another').addEventListener('click', choosePhoto);
$('file').addEventListener('change', () => selectPhoto($('file').files[0]));
$('remove').addEventListener('click', removePhoto);
$('close-dialog').addEventListener('click', () => photoDialog.close());
photoDialog.addEventListener('close', () => {
  state.revision++;
  $('choose').disabled = false;
  clearError();
  release(state.candidate); state.candidate = null;
  $('candidate').removeAttribute('src');
  $('choose').focus();
});
$('use-photo').addEventListener('click', () => {
  if (!state.candidate) return;
  release(state.photo); state.photo = state.candidate; state.candidate = null;
  renderPhoto(); photoDialog.close();
  $('photo-status').textContent = 'Profile photo selected. You can change or remove it.';
});
document.querySelectorAll('[data-state]').forEach(button => button.addEventListener('click', () => {
  state.revision++;
  clearError();
  if (button.dataset.state === 'empty') removePhoto();
  else {
    release(state.photo); state.photo = samplePhoto; renderPhoto();
    feedback('The campus image is a sample. Use Change photo to preview your own.');
    if (button.dataset.state === 'error') { markState('error'); errorDialog.showModal(); }
  }
  $('screen-scroll').scrollTop = 0;
}));
function setBusy(busy) {
  state.busy = busy;
  errorDialog.querySelectorAll('button').forEach(button => button.disabled = busy);
  $('retry').textContent = busy ? 'Retrying…' : 'Retry upload';
  errorDialog.setAttribute('aria-busy', String(busy));
}
// shortcut: upload outcomes are simulated in this design preview; connect the existing native upload on implementation.
$('retry').addEventListener('click', async () => {
  if (state.busy) return;
  setBusy(true);
  await new Promise(resolve => setTimeout(resolve, 550));
  setBusy(false); errorDialog.close(); renderPhoto();
  feedback('Retry success preview. In the app, registration continues only after the server confirms completion.');
});
errorDialog.addEventListener('cancel', event => { if (state.busy) event.preventDefault(); });
$('without-photo').addEventListener('click', () => {
  removePhoto(); errorDialog.close();
  feedback('Default-avatar recovery selected. In the app, clear the pending photo before retrying registration completion.');
});
$('dismiss-error').addEventListener('click', () => { errorDialog.close(); renderPhoto(); });
$('student-form').addEventListener('submit', event => {
  event.preventDefault();
  feedback('Profile preview complete. The real app next checks your student details on the server, then opens Personalize. Your optional photo does not block this step.');
});
$('back').addEventListener('click', () => feedback('Back in the app keeps the existing registration exit behavior. This preview leaves your photo and student details in place.'));
window.addEventListener('pagehide', () => { release(state.photo); release(state.candidate); });
renderPhoto();
if (new URLSearchParams(location.search).has('device')) document.documentElement.classList.add('device');
const initialState = new URLSearchParams(location.search).get('state');
if (['selected', 'error'].includes(initialState)) document.querySelector(`[data-state="${initialState}"]`).click();
