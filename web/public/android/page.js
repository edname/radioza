// /android/ puslapis: naujausia versija iš latest.json (tą patį failą tikrina programa). Senas JS – veikia visur.
(function () {
  var x = new XMLHttpRequest();
  x.open('GET', '/android/latest.json?t=' + Date.now());
  x.onload = function () {
    if (x.status !== 200) return;
    var v;
    try { v = JSON.parse(x.responseText); } catch (e) { return; }
    if (!v || !v.url) return;
    function $(id) { return document.getElementById(id); }
    $('dl').href = v.url;
    $('dl-text').textContent = 'Atsisiųsti RadioZA ' + v.versionName;
    $('ver').textContent = 'RadioZA ' + v.versionName;
    if (v.notes) $('notes').textContent = 'Kas naujo: ' + v.notes;
    var mb = v.size ? (v.size / 1048576).toFixed(1).replace('.', ',') + ' MB · ' : '';
    var meta = $('meta');
    meta.textContent = mb + 'Android 10 ar naujesnis' + (v.date ? ' · ' + v.date : '') + '. ';
    if (v.sha256) {
      var c = document.createElement('code');
      c.textContent = 'SHA-256 ' + v.sha256;
      meta.appendChild(document.createElement('br'));
      meta.appendChild(c);
    }
  };
  x.send();
})();
