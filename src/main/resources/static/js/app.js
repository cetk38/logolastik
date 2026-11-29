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
