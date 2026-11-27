from __future__ import annotations

import threading


class Budget:
    """一次提问共享的硬预算：工具调用 / 迭代轮次 / 递归上限。"""

    def __init__(self, max_tool_calls: int = 8, max_iterations: int = 10, recursion_limit: int = 50) -> None:
        self.max_tool_calls = max_tool_calls
        self.max_iterations = max_iterations
        self.recursion_limit = recursion_limit
        self._tool_calls = 0
        self._iterations = 0
        self._lock = threading.Lock()

    @property
    def tool_calls(self) -> int:
        with self._lock:
            return self._tool_calls

    @property
    def iterations(self) -> int:
        with self._lock:
            return self._iterations

    def reserve_tool(self) -> bool:
        with self._lock:
            if self._tool_calls >= self.max_tool_calls:
                return False
            self._tool_calls += 1
            return True

    def tick_iteration(self) -> bool:
        with self._lock:
            if self._iterations >= self.max_iterations:
                return False
            self._iterations += 1
            return True

    def can_take_tool(self) -> bool:
        with self._lock:
            return self._tool_calls < self.max_tool_calls

    def can_iterate(self) -> bool:
        with self._lock:
            return self._iterations < self.max_iterations

    def reset(self) -> None:
        with self._lock:
            self._tool_calls = 0
            self._iterations = 0

    def snapshot(self) -> dict:
        with self._lock:
            return {
                "tool_calls": self._tool_calls,
                "max_tool_calls": self.max_tool_calls,
                "iterations": self._iterations,
                "max_iterations": self.max_iterations,
                "recursion_limit": self.recursion_limit,
            }
