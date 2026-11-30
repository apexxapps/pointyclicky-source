package org.scummvm.scummvm;

/**
 * Ours (PointyClicky's hosted engine): ScummVM.java's constructor takes one; its
 * own lives in ScummVMActivity.java, which a host doesn't carry.
 */
public interface MyScummVMDestroyedCallback {
	void handle(int exitResult);
}
