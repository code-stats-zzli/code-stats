function loadList() {
  fetch('/api/list?type=all').then(function (r) { return r.json(); }).then(function (d) {
    var box = document.getElementById('list');
    (d.items || []).forEach(function (it) {
      var wrap = document.createElement('div');
      wrap.innerHTML = '<button onclick="loadDetail(' + it.id + ')">详情-' + it.id + '</button>'
        + '<button onclick="updateItem(' + it.id + ')">编辑-' + it.id + '</button>'
        + '<button onclick="deleteItem(' + it.id + ')">删除-' + it.id + '</button>'
        + '<button onclick="download(' + it.id + ')">下载-' + it.id + '</button>';
      box.appendChild(wrap);
    });
  });
}
function loadDetail(id) { fetch('/api/detail/' + id + '?view=full'); }
function updateItem(id) {
  fetch('/api/update/' + id, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ id: id, name: 'test' }) });
}
function deleteItem(id) { fetch('/api/delete/' + id, { method: 'DELETE' }); }
function download(id) { fetch('/api/download/' + id + '.zip'); }
function search() {
  fetch('/api/search', { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: 'keyword=test' });
}
