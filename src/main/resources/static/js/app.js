// Çift gönderimi önler: yavaş bağlantıda düğmeye iki kez basılınca form iki kez gitmesin.
document.addEventListener("submit", (event) => {
  const form = event.target;
  if (!(form instanceof HTMLFormElement) || form.method.toLowerCase() !== "post") {
    return;
  }
  // Onay isteyen form (data-confirm): vazgeçilirse gönderilmez.
  if (form.dataset.confirm && !window.confirm(form.dataset.confirm)) {
    event.preventDefault();
    return;
  }
  if (form.dataset.submitting === "true") {
    event.preventDefault();
    return;
  }
  form.dataset.submitting = "true";
});

// htmx isteği hata verince (5xx, 4xx ya da bağlantı yok) uyarı gösterilir; yönlendirme
// başlığı (HX-Redirect) taşıyan yanıtları htmx zaten kendisi işler.
function showRequestError(event) {
  const xhr = event.detail && event.detail.xhr;
  if (xhr && xhr.getResponseHeader && xhr.getResponseHeader("HX-Redirect")) {
    return;
  }
  const box = document.getElementById("istek-hatasi");
  if (box) {
    box.hidden = false;
  }
}
document.addEventListener("htmx:responseError", showRequestError);
document.addEventListener("htmx:sendError", showRequestError);

document.addEventListener("click", (event) => {
  if (event.target instanceof Element && event.target.closest("[data-reload]")) {
    window.location.reload();
  }
});

// "Yazdır" düğmeleri (data-print): tarayıcının yazdırma penceresini açar.
document.addEventListener("click", (event) => {
  if (event.target instanceof Element && event.target.closest("[data-print]")) {
    window.print();
  }
});

// Geri tuşuyla dönülen sayfada form yeniden gönderilebilsin.
window.addEventListener("pageshow", () => {
  document.querySelectorAll("form[data-submitting]").forEach((form) => {
    delete form.dataset.submitting;
  });
});

// "Tamamı" gibi doldurma düğmeleri (data-fill): verilen alanı tek dokunuşla doldurur.
// Betik yoksa bağlantı sayfayı alan dolu olarak yeniden açar. Alana odaklanılmaz: telefonda
// klavye açılıp alttaki düğmeleri örtmesin.
document.addEventListener("click", (event) => {
  const trigger = event.target instanceof Element ? event.target.closest("[data-fill]") : null;
  if (!trigger) {
    return;
  }
  const field = document.getElementById(trigger.dataset.fill);
  if (field instanceof HTMLInputElement) {
    event.preventDefault();
    field.value = trigger.dataset.fillValue ?? "";
  }
});

// Ana ekrandaki aylık grafik: sütuna dokununca (telefonda üzerine gelme yok) o ayın tutarı
// grafiğin altındaki satırda yazar. Betik yoksa satır bu ayı gösterir; tutarlar ayrıca ekran
// okuyucu tablosunda vardır.
document.addEventListener("click", (event) => {
  const bar = event.target instanceof Element ? event.target.closest("[data-chart-bar]") : null;
  if (!bar) {
    return;
  }
  const chart = bar.closest("[data-chart]");
  const readout = chart && chart.querySelector("[data-chart-readout]");
  if (!readout) {
    return;
  }
  readout.textContent = bar.dataset.label;
  chart.querySelectorAll("[data-chart-bar]").forEach((other) => {
    other.toggleAttribute("data-selected", other === bar);
  });
});
