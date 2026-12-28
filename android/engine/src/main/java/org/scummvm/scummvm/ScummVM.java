/* ScummVM - Graphic Adventure Engine
 *
 * ScummVM is the legal property of its developers, whose names
 * are too numerous to list here. Please refer to the COPYRIGHT
 * file distributed with this source distribution.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 *
 */

package org.scummvm.scummvm;

import android.content.res.AssetManager;
import android.graphics.PixelFormat;
import android.media.midi.MidiDevice;
import android.util.Log;
import android.view.SurfaceHolder;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Scanner;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.egl.EGLSurface;
import javax.microedition.khronos.opengles.GL10;

public abstract class ScummVM implements SurfaceHolder.Callback,
	   CompatHelpers.SystemInsets.SystemInsetsListener, Runnable {
	public static final int SHOW_ON_SCREEN_MENU = 1;
	public static final int SHOW_ON_SCREEN_INPUT_MODE = 2;

	final protected static String LOG_TAG = "ScummVM";
	final private AssetManager _asset_manager;
	final private Object _sem_surface;
	final private MyScummVMDestroyedCallback _svm_destroyed_callback;

	private EGL10 _egl;
	private EGLDisplay _egl_display = EGL10.EGL_NO_DISPLAY;
	private EGLConfig _egl_config;
	private EGLContext _egl_context = EGL10.EGL_NO_CONTEXT;
	private EGLSurface _egl_surface = EGL10.EGL_NO_SURFACE;

	private SurfaceHolder _surface_holder;
	private int _surface_width, _surface_height;	// the last one's size
	// Hosted: the holder the engine's EGL surface draws into (null: off the screen),
	// and whether a session is running, so polling (surfaceDestroyed waits on both).
	private SurfaceHolder _window_holder;
	private boolean _in_session;
	// The longest surfaceDestroyed waits for the engine to let go (a long load polls late).
	private static final long LET_GO_WAIT_MS = 1500;
	private int bitsPerPixel;

	private boolean _assetsUpdated;
	private String[] _args;

	private native void create(AssetManager asset_manager,
	                           EGL10 egl,
	                           EGLDisplay egl_display,
	                           boolean assetsUpdated);
	private native void destroy();
	private native void setSurface(int width, int height, int bpp);
	@SuppressWarnings("ConfusingMainMethod")
	private native int main(String[] args);

	// pause the engine and all native threads
	final public native void setPause(boolean pause);
	// Feed an event to ScummVM.  Safe to call from other threads.
	final public native void pushEvent(int type, int arg1, int arg2, int arg3,
										int arg4, int arg5, int arg6);
	// Update the 3D touch controls
	final public native void setupTouchMode(int oldValue, int newValue);
	final public native void updateTouch(int action, int ptr, int x, int y);

	final public native void syncVirtkeyboardState(boolean newState);

	public static native void setDefaultAudioValues(int sampleRate, int framesPerBurst);
	public static native void notifyAudioDisconnect();

	final public native String getNativeVersionInfo();

	// CompatHelpers.WindowInsets.SystemInsetsListener interface
	@Override
	final public native void systemInsetsUpdated(int[] gestureInsets, int[] systemInsets, int[] cutoutInsets);

	// Callbacks from C++ peer instance
	/** @noinspection unused */ @Keep
	abstract protected void getDPI(float[] values);
	/** @noinspection unused */ @Keep
	abstract protected void displayMessageOnOSD(String msg);
	/** @noinspection unused */ @Keep
	abstract protected void openUrl(String url);
	/** @noinspection unused */ @Keep
	abstract protected boolean hasTextInClipboard();
	/** @noinspection unused */ @Keep
	abstract protected String getTextFromClipboard();
	/** @noinspection unused */ @Keep
	abstract protected boolean setTextInClipboard(String text);
	/** @noinspection unused */ @Keep
	abstract protected boolean isConnectionLimited();
	/** @noinspection unused */ @Keep
	abstract protected void setWindowCaption(String caption);
	/** @noinspection unused */ @Keep
	abstract protected void showVirtualKeyboard(boolean enable);
	/** @noinspection unused */ @Keep
	abstract protected void showOnScreenControls(int enableMask);
	/** @noinspection unused */ @Keep
	abstract protected void setTouchMode(int touchMode);
	/** @noinspection unused */ @Keep
	abstract protected int getTouchMode();
	/** @noinspection unused */ @Keep
	abstract protected void setOrientation(int orientation);
	/** @noinspection unused */ @Keep
	abstract protected String getScummVMBasePath();
	/** @noinspection unused */ @Keep
	abstract protected String getScummVMConfigPath();
	/** @noinspection unused */ @Keep
	abstract protected String getScummVMLogPath();
	/** @noinspection unused */ @Keep
	abstract protected void setCurrentGame(String target);
	/** @noinspection unused */ @Keep
	abstract protected void notifyHTTPService(int localPort, boolean minimal);
	/** @noinspection unused */ @Keep
	abstract protected TextToSpeechManager getTTSManager();
	/** @noinspection unused */ @Keep
	abstract protected String[] getMIDIDevices();
	/** @noinspection unused */ @Keep
	abstract protected MidiDevice openMIDIDevice(int device, int[] portId);
	/** @noinspection unused */ @Keep
	abstract protected String[] getSysArchives();
	/** @noinspection unused */ @Keep
	abstract protected String[] getAllStorageLocations();
	/** @noinspection unused */ @Keep
	abstract protected SAFFSTree getNewSAFTree(boolean write, String initialURI, String prompt);
	/** @noinspection unused */ @Keep
	abstract protected SAFFSTree[] getSAFTrees();
	/** @noinspection unused */ @Keep
	abstract protected SAFFSTree findSAFTree(String name);
	/** @noinspection unused */ @Keep
	abstract protected int exportBackup(String prompt);
	/** @noinspection unused */ @Keep
	abstract protected int importBackup(String prompt, String path);

	@SuppressWarnings("ClassEscapesDefinedScope")
	public ScummVM(AssetManager asset_manager, SurfaceHolder holder, final MyScummVMDestroyedCallback scummVMDestroyedCallback) {
		_asset_manager = asset_manager;
		_sem_surface = new Object();
		_svm_destroyed_callback = scummVMDestroyedCallback;
		if (holder != null)	// hosted: the play screen hands its holder over later (attachHolder)
			holder.addCallback(this);
	}

	// Host embedding (PointyClicky): a host's subclass returns true and its
	// engine thread serves one game session after another for the life of the
	// process (scummvm_main() once per waitForSession()), the backend staying up
	// between them. The play screen's SurfaceView changes with each Activity: the
	// host hands each new holder over with attachHolder().
	protected boolean hosted() { return false; }
	/** Hosted: blocks until the host starts a game (its arguments); null ends the thread. */
	protected String[] waitForSession() { return null; }
	/** Hosted: a session ended with scummvm_main()'s exit code. */
	protected void sessionEnded(int code) {}

	final public void attachHolder(SurfaceHolder holder) {
		holder.addCallback(this);
	}

	final public String getInstallingScummVMVersionInfo() {
		return getNativeVersionInfo();
	}

	// SurfaceHolder callback
	final public void surfaceCreated(@NonNull SurfaceHolder holder) {
		Log.d(LOG_TAG, "surfaceCreated");

		// no need to do anything, surfaceChanged() will be called in any case
	}

	// SurfaceHolder callback
	final public void surfaceChanged(@NonNull SurfaceHolder holder, int format,
										int width, int height) {

		PixelFormat pixelFormat = new PixelFormat();
		PixelFormat.getPixelFormatInfo(format, pixelFormat);
		bitsPerPixel = pixelFormat.bitsPerPixel;

		Log.d(LOG_TAG, String.format(Locale.ROOT, "surfaceChanged: %dx%d (%d: %dbpp)",
										width, height, format, bitsPerPixel));

		synchronized(_sem_surface) {
			_surface_width = width;
			_surface_height = height;
			_surface_holder = holder;
			// store values for the native code
			// make sure to do it before notifying the lock
			// as it leads to a race condition otherwise
			// Hosted: and after the holder, under the lock: the engine thread takes
			// a new surface as soon as it sees the change (hostScreenBack), and
			// must find this holder, never the gap that makes one off the screen.
			setSurface(width, height, bitsPerPixel);
			_sem_surface.notifyAll();
		}
	}

	// SurfaceHolder callback
	final public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
		Log.d(LOG_TAG, "surfaceDestroyed");

		synchronized(_sem_surface) {
			// Hosted: a play screen that's gone may say so after the next one
			// has handed its surface over; only the current surface is lost.
			boolean current = _surface_holder == holder;
			if (current || !hosted())
				_surface_holder = null;
			// Hosted: never return while the engine still draws into this surface
			// (Android's rule for surfaceDestroyed, as GLSurfaceView keeps it; a
			// driver may crash on a window that's gone). The size said again makes
			// the engine take a surface afresh at its next poll, or at once while
			// paused (hostScreenBack): off the screen, as there's none now. Between
			// sessions it has already let go (letGoOfTheScreen).
			if (hosted() && _window_holder == holder) {
				if (current)
					setSurface(_surface_width, _surface_height, bitsPerPixel);
				_sem_surface.notifyAll();
				long until = System.currentTimeMillis() + LET_GO_WAIT_MS;
				try {
					while (_window_holder == holder && _in_session) {
						long left = until - System.currentTimeMillis();
						if (left <= 0) {
							Log.w(LOG_TAG, "The engine still holds the surface that's going");
							break;
						}
						_sem_surface.wait(left);
					}
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			}
			_sem_surface.notifyAll();
			if (hosted() && !current)
				return;
		}

		// Don't call when EGL is not init:
		// this avoids polluting the static variables with obsolete values
		// Hosted: the last size stays, for a picture made off the screen (initSurface).
		if (_egl != null && !hosted()) {
			// clear values for the native code
			setSurface(0, 0, 0);
		}
	}

	final public void setAssetsUpdated(boolean assetsUpdated) {
		_assetsUpdated = assetsUpdated;
	}

	final public void setArgs(String[] args) {
		_args = args;
	}

	final public void run() {
		try {
			// wait for the surfaceChanged callback
			synchronized(_sem_surface) {
				// Hosted: the engine thread starts before any play screen (detection,
				// save listings); EGL needs no surface until a session draws.
				while (_surface_holder == null && !hosted())
					_sem_surface.wait();
			}

			initEGL();
		} catch (Exception e) {
			deinitEGL();

			throw new RuntimeException("Error preparing the ScummVM thread", e);
		}

		create(_asset_manager, _egl, _egl_display,
				_assetsUpdated);

		int res = 0;
		if (hosted()) {
			String[] args;
			while ((args = waitForSession()) != null) {
				synchronized(_sem_surface) {
					_in_session = true;
				}
				res = main(args);
				letGoOfTheScreen();
				sessionEnded(res);
			}
		} else {
			res = main(_args);
		}

		destroy();

		deinitEGL();

		// Don't exit force-ably here!
		if (_svm_destroyed_callback != null) {
			_svm_destroyed_callback.handle(res);
		}
	}

	private void initEGL() throws Exception {
		_egl = (EGL10)EGLContext.getEGL();
		_egl_display = _egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY);

		int[] version = new int[2];
		_egl.eglInitialize(_egl_display, version);
		Log.d(LOG_TAG, String.format(Locale.ROOT, "EGL version %d.%d initialized", version[0], version[1]));

		int[] num_config = new int[1];
		_egl.eglGetConfigs(_egl_display, null, 0, num_config);

		final int numConfigs = num_config[0];

		if (numConfigs <= 0)
			throw new IllegalArgumentException("No EGL configs");

		EGLConfig[] configs = new EGLConfig[numConfigs];
		_egl.eglGetConfigs(_egl_display, configs, numConfigs, num_config);

		// Android's eglChooseConfig is busted in several versions and
		// devices so we have to filter/rank the configs ourselves.
		_egl_config = chooseEglConfig(configs, version);

		int EGL_CONTEXT_CLIENT_VERSION = 0x3098;
		int[] attrib_list = { EGL_CONTEXT_CLIENT_VERSION, 2,
		                      EGL10.EGL_NONE };
		_egl_context = _egl.eglCreateContext(_egl_display, _egl_config,
		                                     EGL10.EGL_NO_CONTEXT, attrib_list);

		if (_egl_context == EGL10.EGL_NO_CONTEXT)
			throw new Exception(String.format(Locale.ROOT, "Failed to create context: 0x%x",
												_egl.eglGetError()));
	}

	/** @noinspection unused
	 * Callback from C++ peer instance
	 */
	@Keep
	final protected EGLSurface initSurface() throws Exception {
		if (hosted())
			_egl_surface = hostedSurface();
		else
			_egl_surface = _egl.eglCreateWindowSurface(_egl_display, _egl_config,
													_surface_holder, null);

		if (_egl_surface == EGL10.EGL_NO_SURFACE)
			throw new Exception(String.format(Locale.ROOT,
				"eglCreateWindowSurface failed: 0x%x", _egl.eglGetError()));

		_egl.eglMakeCurrent(_egl_display, _egl_surface, _egl_surface,
							_egl_context);

		GL10 gl = (GL10)_egl_context.getGL();

		Log.i(LOG_TAG, String.format(Locale.ROOT, "Using EGL %s (%s); GL %s/%s (%s)",
						_egl.eglQueryString(_egl_display, EGL10.EGL_VERSION),
						_egl.eglQueryString(_egl_display, EGL10.EGL_VENDOR),
						gl.glGetString(GL10.GL_VERSION),
						gl.glGetString(GL10.GL_RENDERER),
						gl.glGetString(GL10.GL_VENDOR)));

		return _egl_surface;
	}

	/**
	 * Hosted: the play screen's surface; while there is none (the app left the front
	 * as a game was coming up), one of the same size off the screen, so the engine
	 * carries on to its next poll, where the host's pause or quit waits for it. The
	 * play screen's own replaces it when it is back (surfaceChanged, resizeSurface).
	 */
	private EGLSurface hostedSurface() throws InterruptedException {
		synchronized(_sem_surface) {
			while (true) {
				EGLSurface surface = EGL10.EGL_NO_SURFACE;
				if (_surface_holder != null) {
					try {
						surface = _egl.eglCreateWindowSurface(_egl_display, _egl_config, _surface_holder, null);
					} catch (RuntimeException e) {	// on its way out: surfaceDestroyed() is about to say so
						Log.w(LOG_TAG, "The surface has gone", e);
					}
				}
				if (surface != null && surface != EGL10.EGL_NO_SURFACE) {
					_window_holder = _surface_holder;
					return surface;
				}
				surface = offScreen();
				if (surface != EGL10.EGL_NO_SURFACE)
					return surface;
				_sem_surface.wait();	// this device draws only to a screen
			}
		}
	}

	/** Hosted, under _sem_surface: a surface the size of the last screen, off the screen. */
	private EGLSurface offScreen() {
		Log.i(LOG_TAG, "No surface: drawing off the screen until there is one");
		_window_holder = null;
		EGLSurface surface = _egl.eglCreatePbufferSurface(_egl_display, _egl_config, new int[] {
			EGL10.EGL_WIDTH, Math.max(1, _surface_width), EGL10.EGL_HEIGHT, Math.max(1, _surface_height), EGL10.EGL_NONE });
		return surface == null ? EGL10.EGL_NO_SURFACE : surface;
	}

	/**
	 * Hosted, engine thread, as a session ends: nothing polls until the next one,
	 * so the play screen's surface is let go now, a surface off the screen made
	 * current in its place (the backend takes the next play screen's at its first
	 * poll). Its swaps meanwhile are refused (EGL_BAD_SURFACE), never drawn.
	 */
	private void letGoOfTheScreen() {
		synchronized(_sem_surface) {
			_in_session = false;
			if (_window_holder != null && _egl != null && _egl_surface != EGL10.EGL_NO_SURFACE) {
				EGLSurface off = offScreen();
				if (off != EGL10.EGL_NO_SURFACE && _egl.eglMakeCurrent(_egl_display, off, off, _egl_context)) {
					_egl.eglDestroySurface(_egl_display, _egl_surface);
					_egl_surface = off;
				} else {
					if (off != EGL10.EGL_NO_SURFACE)
						_egl.eglDestroySurface(_egl_display, off);
					_egl.eglMakeCurrent(_egl_display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, _egl_context);
					_egl.eglDestroySurface(_egl_display, _egl_surface);
					_egl_surface = EGL10.EGL_NO_SURFACE;
				}
				_window_holder = null;
			}
			_sem_surface.notifyAll();
		}
	}

	/** @noinspection unused
	 * Callback from C++ peer instance
	 */
	@Keep
	final protected void deinitSurface() {
		if (_egl_display != EGL10.EGL_NO_DISPLAY) {
			_egl.eglMakeCurrent(_egl_display, EGL10.EGL_NO_SURFACE,
								EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);

			if (_egl_surface != EGL10.EGL_NO_SURFACE)
				_egl.eglDestroySurface(_egl_display, _egl_surface);
		}

		_egl_surface = EGL10.EGL_NO_SURFACE;
		// Hosted: the surface is let go; a surfaceDestroyed() waiting for that goes on.
		synchronized(_sem_surface) {
			_window_holder = null;
			_sem_surface.notifyAll();
		}
	}

	/** @noinspection unused
	 * Callback from C++ peer instance
	 */
	@Keep
	final protected int eglVersion() {
		String version = _egl.eglQueryString(_egl_display, EGL10.EGL_VERSION);
		if (version == null) {
			// 1.0
			return 0x00010000;
		}

		Scanner versionScan = new Scanner(version).useLocale(Locale.ROOT).useDelimiter("[ .]");
		int versionInt = versionScan.nextInt() << 16;
		versionInt |= versionScan.nextInt() & 0xffff;
		return versionInt;
	}

	private void deinitEGL() {
		if (_egl_display != EGL10.EGL_NO_DISPLAY) {
			_egl.eglMakeCurrent(_egl_display, EGL10.EGL_NO_SURFACE,
								EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);

			if (_egl_surface != EGL10.EGL_NO_SURFACE)
				_egl.eglDestroySurface(_egl_display, _egl_surface);

			if (_egl_context != EGL10.EGL_NO_CONTEXT)
				_egl.eglDestroyContext(_egl_display, _egl_context);

			_egl.eglTerminate(_egl_display);
		}

		_egl_surface = EGL10.EGL_NO_SURFACE;
		_egl_context = EGL10.EGL_NO_CONTEXT;
		_egl_config = null;
		_egl_display = EGL10.EGL_NO_DISPLAY;
		_egl = null;
	}

	private static final int[] s_eglAttribs = {
		EGL10.EGL_CONFIG_ID,
		EGL10.EGL_BUFFER_SIZE,
		EGL10.EGL_RED_SIZE,
		EGL10.EGL_GREEN_SIZE,
		EGL10.EGL_BLUE_SIZE,
		EGL10.EGL_ALPHA_SIZE,
		EGL10.EGL_CONFIG_CAVEAT,
		EGL10.EGL_DEPTH_SIZE,
		EGL10.EGL_LEVEL,
		EGL10.EGL_MAX_PBUFFER_WIDTH,
		EGL10.EGL_MAX_PBUFFER_HEIGHT,
		EGL10.EGL_MAX_PBUFFER_PIXELS,
		EGL10.EGL_NATIVE_RENDERABLE,
		EGL10.EGL_NATIVE_VISUAL_ID,
		EGL10.EGL_NATIVE_VISUAL_TYPE,
		EGL10.EGL_SAMPLE_BUFFERS,
		EGL10.EGL_SAMPLES,
		EGL10.EGL_STENCIL_SIZE,
		EGL10.EGL_SURFACE_TYPE,
		EGL10.EGL_TRANSPARENT_TYPE,
		EGL10.EGL_TRANSPARENT_RED_VALUE,
		EGL10.EGL_TRANSPARENT_GREEN_VALUE,
		EGL10.EGL_TRANSPARENT_BLUE_VALUE,
		EGL10.EGL_RENDERABLE_TYPE
	};
	final private static int EGL_OPENGL_ES_BIT = 1;
	final private static int EGL_OPENGL_ES2_BIT = 4;

	final private class EglAttribs  {

		LinkedHashMap<Integer, Integer> _lhm;

		public EglAttribs(EGLConfig config) {
			_lhm = new LinkedHashMap<>(s_eglAttribs.length);

			int[] value = new int[1];

			// prevent throwing IllegalArgumentException
			if (_egl_display == null || config == null) {
				return;
			}

			for (int i : s_eglAttribs) {
				_egl.eglGetConfigAttrib(_egl_display, config, i, value);

				_lhm.put(i, value[0]);
			}
		}

		private int weightBits(int attr, int size) {
			final int value = get(attr);

			int score = 0;

			if (value == size || (size > 0 && value > size))
				score += 10;

			// penalize for wasted bits
			if (value > size)
				score -= value - size;

			return score;
		}

		public int weight() {
			int score = 10000;

			if (get(EGL10.EGL_CONFIG_CAVEAT) != EGL10.EGL_NONE)
				score -= 1000;

			// If there is a config with EGL_OPENGL_ES2_BIT it must be favored
			// This attribute can only be checked with EGL 1.3 but it may be present on older versions
			if ((get(EGL10.EGL_RENDERABLE_TYPE) & EGL_OPENGL_ES2_BIT) > 0)
				score += 5000;

			// less MSAA is better
			score -= get(EGL10.EGL_SAMPLES) * 100;

			// Must be at least 565, but then smaller is better
			score += weightBits(EGL10.EGL_RED_SIZE, 5);
			score += weightBits(EGL10.EGL_GREEN_SIZE, 6);
			score += weightBits(EGL10.EGL_BLUE_SIZE, 5);
			score += weightBits(EGL10.EGL_ALPHA_SIZE, 0);
			// Prefer 24 bits depth
			score += weightBits(EGL10.EGL_DEPTH_SIZE, 24);
			score += weightBits(EGL10.EGL_STENCIL_SIZE, 8);

			return score;
		}

		@NonNull
		public String toString() {
			String s;

			if (get(EGL10.EGL_ALPHA_SIZE) > 0)
				s = String.format(Locale.ROOT, "[%d] RGBA%d%d%d%d",
									get(EGL10.EGL_CONFIG_ID),
									get(EGL10.EGL_RED_SIZE),
									get(EGL10.EGL_GREEN_SIZE),
									get(EGL10.EGL_BLUE_SIZE),
									get(EGL10.EGL_ALPHA_SIZE));
			else
				s = String.format(Locale.ROOT, "[%d] RGB%d%d%d",
									get(EGL10.EGL_CONFIG_ID),
									get(EGL10.EGL_RED_SIZE),
									get(EGL10.EGL_GREEN_SIZE),
									get(EGL10.EGL_BLUE_SIZE));

			if (get(EGL10.EGL_DEPTH_SIZE) > 0)
				s += String.format(Locale.ROOT, " D%d", get(EGL10.EGL_DEPTH_SIZE));

			if (get(EGL10.EGL_STENCIL_SIZE) > 0)
				s += String.format(Locale.ROOT, " S%d", get(EGL10.EGL_STENCIL_SIZE));

			if (get(EGL10.EGL_SAMPLES) > 0)
				s += String.format(Locale.ROOT, " MSAAx%d", get(EGL10.EGL_SAMPLES));

			if ((get(EGL10.EGL_SURFACE_TYPE) & EGL10.EGL_WINDOW_BIT) > 0)
				s += " W";
			if ((get(EGL10.EGL_SURFACE_TYPE) & EGL10.EGL_PBUFFER_BIT) > 0)
				s += " P";
			if ((get(EGL10.EGL_SURFACE_TYPE) & EGL10.EGL_PIXMAP_BIT) > 0)
				s += " X";

			if ((get(EGL10.EGL_RENDERABLE_TYPE) & EGL_OPENGL_ES_BIT) > 0)
				s += " ES";
			if ((get(EGL10.EGL_RENDERABLE_TYPE) & EGL_OPENGL_ES2_BIT) > 0)
				s += " ES2";


			switch (get(EGL10.EGL_CONFIG_CAVEAT)) {
			case EGL10.EGL_NONE:
				break;

			case EGL10.EGL_SLOW_CONFIG:
				s += " SLOW";
				break;

			case EGL10.EGL_NON_CONFORMANT_CONFIG:
				s += " NON_CONFORMANT";

			default:
				s += String.format(Locale.ROOT, " unknown CAVEAT 0x%x",
									get(EGL10.EGL_CONFIG_CAVEAT));
			}

			return s;
		}

		public Integer get(Integer key) {
			if (_lhm.containsKey(key) && _lhm.get(key) != null) {
				return _lhm.get(key);
			} else {
				return 0;
			}
		}
	}

	private EGLConfig chooseEglConfig(EGLConfig[] configs, int[] version) {
		EGLConfig res = configs[0];
		int bestScore = -1;

		Log.d(LOG_TAG, "EGL configs:");

		for (EGLConfig config : configs) {
			if (config != null) {
				boolean good = true;

				EglAttribs attr = new EglAttribs(config);

				// must have
				if ((attr.get(EGL10.EGL_SURFACE_TYPE) & EGL10.EGL_WINDOW_BIT) == 0)
					good = false;

				if (version[0] >= 2 ||
					(version[0] == 1 && version[1] >= 3)) {
					// EGL_OPENGL_ES2_BIT is only supported since EGL 1.3
					if ((attr.get(EGL10.EGL_RENDERABLE_TYPE) & EGL_OPENGL_ES2_BIT) == 0)
						good = false;
				}
				if (attr.get(EGL10.EGL_BUFFER_SIZE) < bitsPerPixel)
					good = false;

				// Force a config with a depth buffer and a stencil buffer when rendering directly on backbuffer
				if ((attr.get(EGL10.EGL_DEPTH_SIZE) == 0) || (attr.get(EGL10.EGL_STENCIL_SIZE) == 0))
					good = false;

				int score = attr.weight();

				Log.d(LOG_TAG, String.format(Locale.ROOT, "%s (%d, %s)", attr, score, good ? "OK" : "NOK"));

				if (!good) {
					continue;
				}

				if (score > bestScore) {
					res = config;
					bestScore = score;
				}
			}
		}

		if (bestScore < 0)
			Log.e(LOG_TAG,
					"Unable to find an acceptable EGL config, expect badness.");

		Log.d(LOG_TAG, String.format(Locale.ROOT, "Chosen EGL config: %s",
										new EglAttribs(res)));

		return res;
	}

	static {
//		// For grabbing with gdb...
//		final boolean sleep_for_debugger = false;
//		if (sleep_for_debugger) {
//			try {
//				Thread.sleep(20 * 1000);
//			} catch (InterruptedException ignored) {
//			}
//		}

		System.loadLibrary("scummvm");
	}
}
