# -*- coding: utf-8 -*-
"""Python-side object proxy for Minecraft objects (B+).

Loaded by ``GpRunner.loadModule()`` and registered in ``sys.modules`` as
``mc_proxy`` before ``zipimporter.py`` runs, so the import hooks and scripts can
``import mc_proxy`` / ``from mc_proxy import McObjectProxy``.

What it does
------------
* ``McObjectProxy`` wraps a live Java object and routes attribute access
  through ``McReflect``: ``player.getInventory()`` and ``player.level`` work
  even in production Fabric where runtime method/field names are intermediary.
* ``McReflectShim`` is what ``from net.luojiayuan.jython.mod.mapping import
  McReflect`` resolves to inside scripts: it delegates to the real Java
  ``McReflect`` and wraps Minecraft objects returned by ``call``/``invoke``.
* ``McApiShim`` wraps the platform-injected ``McApi`` object so chained calls
  like ``McApi.playerOf(src).getInventory()`` keep working.

Wrapping policy: a value is wrapped when its runtime class name starts with one
of ``WRAP_PREFIXES`` (MC namespaces by default). Strings, numbers, collections
and other non-MC objects are returned untouched — use ``.unwrap()`` to get the
raw Java object back.
"""

import sys

#: Namespaces whose objects are wrapped by default.
MC_PREFIXES = ('net.minecraft.', 'com.mojang.', 'net.fabricmc.')

_WRAP_PREFIXES = MC_PREFIXES


# ---------------------------------------------------------------------------
# Configuration / helpers
# ---------------------------------------------------------------------------

def set_wrap_prefixes(prefixes):
    """Overrides the namespaces that trigger wrapping (used by unit tests)."""
    global _WRAP_PREFIXES
    _WRAP_PREFIXES = tuple(prefixes)


def _java():
    import java
    return java


def _raw_mcreflect():
    """The real (Java) McReflect class; resolved lazily to avoid import cycles."""
    return _java().type('net.luojiayuan.jython.mod.mapping.McReflect')


def _runtime_class_name(obj):
    if obj is None:
        return ''
    try:
        return _raw_mcreflect().runtimeClassName(obj)
    except BaseException:
        return ''


def _should_wrap(obj):
    if obj is None or isinstance(obj, McObjectProxy):
        return False
    name = _runtime_class_name(obj)
    return bool(name) and name.startswith(_WRAP_PREFIXES)


def unwrap(value):
    """Returns the raw Java object behind a proxy (identity for raw values)."""
    if isinstance(value, McObjectProxy):
        return object.__getattribute__(value, '_target')
    if isinstance(value, McApiShim):
        return object.__getattribute__(value, '_api')
    return value


def _unwrap_args(args):
    return tuple(unwrap(a) for a in args)


def wrap(value):
    """Wraps a Minecraft object in :class:`McObjectProxy` when appropriate."""
    if _should_wrap(value):
        return McObjectProxy(value)
    return value


# ---------------------------------------------------------------------------
# Object proxy
# ---------------------------------------------------------------------------

class McObjectProxy(object):
    """Attribute/method proxy for a live Minecraft Java object."""

    __slots__ = ('_target', '_attrs')

    def __init__(self, target):
        object.__setattr__(self, '_target', target)
        object.__setattr__(self, '_attrs', {})

    # -- explicit API -----------------------------------------------------

    def unwrap(self):
        return object.__getattribute__(self, '_target')

    def typeName(self):
        return _runtime_class_name(self.unwrap())

    def isInstance(self, namedClass):
        return _raw_mcreflect().isInstance(self.unwrap(), namedClass)

    # -- attribute protocol ----------------------------------------------

    def __getattr__(self, name):
        if name.startswith('_'):
            raise AttributeError(name)
        target = object.__getattribute__(self, '_target')
        cache = object.__getattribute__(self, '_attrs')
        kind = cache.get(name)
        raw = _raw_mcreflect()
        if kind is None:
            if raw.hasMethod(target, name):
                kind = 'method'
            elif raw.hasField(target, name):
                kind = 'field'
            else:
                raise AttributeError(name)
            cache[name] = kind
        if kind == 'field':
            return wrap(raw.getField(target, name))

        def _call(*args):
            return wrap(raw.invoke(target, name, *_unwrap_args(args)))

        return _call

    def __setattr__(self, name, value):
        if name.startswith('_'):
            object.__setattr__(self, name, value)
            return
        target = object.__getattribute__(self, '_target')
        raw = _raw_mcreflect()
        if raw.hasField(target, name):
            raw.setField(target, name, unwrap(value))
            object.__getattribute__(self, '_attrs')[name] = 'field'
            return
        raise AttributeError(name)

    # -- misc -------------------------------------------------------------

    def __repr__(self):
        try:
            return 'McObjectProxy(%s)' % self.typeName()
        except BaseException:
            return 'McObjectProxy'

    def __eq__(self, other):
        if isinstance(other, McObjectProxy):
            return self.unwrap() is other.unwrap()
        return self.unwrap() == other

    def __hash__(self):
        return hash(self.unwrap())


# ---------------------------------------------------------------------------
# McReflect shim (what scripts import as McReflect)
# ---------------------------------------------------------------------------

class McReflectShim(object):
    """Delegates to the Java McReflect and wraps returned Minecraft objects."""

    @staticmethod
    def call(className, methodName, instance=None, *args):
        result = _raw_mcreflect().call(
            className, methodName, unwrap(instance), *_unwrap_args(args))
        return wrap(result)

    @staticmethod
    def invoke(target, methodName, *args):
        result = _raw_mcreflect().invoke(unwrap(target), methodName, *_unwrap_args(args))
        return wrap(result)

    @staticmethod
    def getClassName(className):
        return _raw_mcreflect().getClassName(className)

    @staticmethod
    def getClass(className):
        return _raw_mcreflect().getClass(className)

    @staticmethod
    def isInstance(target, className):
        return _raw_mcreflect().isInstance(unwrap(target), className)

    @staticmethod
    def runtimeClassName(target):
        return _raw_mcreflect().runtimeClassName(unwrap(target))

    @staticmethod
    def hasMethod(target, methodName):
        return _raw_mcreflect().hasMethod(unwrap(target), methodName)

    @staticmethod
    def hasField(target, fieldName):
        return _raw_mcreflect().hasField(unwrap(target), fieldName)

    @staticmethod
    def getField(target, fieldName):
        return wrap(_raw_mcreflect().getField(unwrap(target), fieldName))

    @staticmethod
    def setField(target, fieldName, value):
        _raw_mcreflect().setField(unwrap(target), fieldName, unwrap(value))

    @staticmethod
    def wrap(target):
        return wrap(target)


# ---------------------------------------------------------------------------
# McApi shim (wraps the platform-injected McApi object)
# ---------------------------------------------------------------------------

class McApiShim(object):
    """Delegates to the Java McApi object, unwrapping args and wrapping results."""

    __slots__ = ('_api',)

    def __init__(self, api):
        object.__setattr__(self, '_api', api)

    def unwrap(self):
        return object.__getattribute__(self, '_api')

    def __getattr__(self, name):
        if name.startswith('_'):
            raise AttributeError(name)
        attr = getattr(object.__getattribute__(self, '_api'), name)
        if callable(attr):
            def _call(*args):
                return wrap(attr(*_unwrap_args(args)))
            return _call
        return attr


# ---------------------------------------------------------------------------
# Module bookkeeping
# ---------------------------------------------------------------------------

def _rebind_globals(namespace):
    """Replaces the raw McApi global with its shim (called by zipimporter)."""
    api = namespace.get('McApi')
    if api is None or isinstance(api, McApiShim):
        return
    try:
        namespace['McApi'] = McApiShim(api)
    except BaseException:
        pass
