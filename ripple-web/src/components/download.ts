/** 서버가 만든 파일(PDF·엑셀)을 받아 저장. 실패하면 서버 오류 문구로 예외. status 409(PDF 브라우저 없음)는 code 로 알려 준다. */
export async function downloadFile(url: string): Promise<void> {
  const res = await fetch(url);
  if (!res.ok) {
    const j = await res.json().catch(() => ({ error: `실패 (${res.status})` }));
    const e = new Error(j.error ?? `실패 (${res.status})`) as Error & { status?: number };
    e.status = res.status;
    throw e;
  }
  const blob = await res.blob();
  const cd = res.headers.get('Content-Disposition') ?? '';
  const m = /filename\*=UTF-8''([^;]+)/.exec(cd);
  const name = m ? decodeURIComponent(m[1]) : 'report';
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = name;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 2000);
}
