declare const qrcode: (typeNumber: number, errorCorrectionLevel: string) => {
  addData(data: string): void;
  make(): void;
  createSvgTag(cellSize?: number, margin?: number): string;
};
export default qrcode;
