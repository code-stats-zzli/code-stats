function doJson() {
  fetch('/api/action/json', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ name: 'tester', token: 'secret-123456', page: 1 })
  });
}
function doForm() {
  fetch('/api/action/form', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: 'a=1&b=hello'
  });
}
function doUpload() {
  var input = document.getElementById('uploadFile');
  if (!input.files || !input.files.length) return;
  var fd = new FormData();
  fd.append('desc', 'fixture');
  fd.append('file', input.files[0]);
  fetch('/api/upload', { method: 'POST', body: fd });
}
fetch('/api/from-js?v=2');
