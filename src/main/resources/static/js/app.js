// Çift gönderimi önler: yavaş bağlantıda düğmeye iki kez basılınca form iki kez gitmesin.
document.addEventListener("submit", (event) => {
  const form = event.target;
  if (!(form instanceof HTMLFormElement) || form.method.toLowerCase() !== "post") {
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
