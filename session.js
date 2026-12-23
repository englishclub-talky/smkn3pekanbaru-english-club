(function () {
  var KEY = "ec_session";

  function read() {
    var raw = null;
    try {
      raw = localStorage.getItem(KEY);
    } catch (e) {
      return null;
    }
    if (!raw) return null;
    try {
      var s = JSON.parse(raw);
      if (!s || !s.token) {
        clear();
        return null;
      }
      if (s.exp && Date.now() > Number(s.exp)) {
        clear();
        return null;
      }
      return s;
    } catch (e) {
      clear();
      return null;
    }
  }

  function save(data) {
    try {
      localStorage.setItem(KEY, JSON.stringify({
        token: data.token,
        email: data.email || "",
        exp: Date.now() + (Number(data.expiresIn) || 0) * 1000
      }));
    } catch (e) {}
  }

  function clear() {
    try {
      localStorage.removeItem(KEY);
    } catch (e) {}
  }

  window.ECSession = { read: read, save: save, clear: clear };
})();
