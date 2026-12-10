const qrImage = document.querySelector('#site-qr');

if (qrImage) {
  const qrUrl = new URL('https://api.qrserver.com/v1/create-qr-code/');
  qrUrl.searchParams.set('size', '220x220');
  qrUrl.searchParams.set('data', window.location.href);
  qrImage.src = qrUrl.toString();
}
