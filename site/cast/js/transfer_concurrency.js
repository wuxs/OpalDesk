// Shared by all file workspaces. Keep control RPCs and casting outside the gate.
export class TransferConcurrency {
  constructor(limit = 2) {
    this.limit = limit;
    this.active = new Set();
  }

  acquire(device) {
    if (!device || this.active.has(device) || this.active.size >= this.limit) return null;
    this.active.add(device);
    let released = false;
    return () => {
      if (released) return;
      released = true;
      this.active.delete(device);
    };
  }
}
