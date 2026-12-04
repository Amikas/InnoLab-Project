import { apiClient } from "./client";
import type { Challenge, CreateChallengeData } from "@/lib/types";

export async function getAllChallenges(): Promise<Challenge[]> {
  try {
    const response = await apiClient.get<Challenge[]>("/api/challenges");
    return response;
  } catch (error) {
    console.error("Failed to fetch challenges:", error);
    // Check if this is an authentication error (shouldn't happen for GET requests now)
    if (error instanceof Error && error.message.includes("403")) {
      console.warn("Unexpected authentication error for challenges endpoint");
      // Fallback: try to show user-friendly message
      throw new Error("Failed to load challenges. Please try again later.");
    }
    // Handle other errors
    if (error instanceof Error) {
      throw new Error("Failed to load challenges. Please try again later.");
    }
    throw error;
  }
}

export async function getChallenge(id: string): Promise<Challenge> {
  try {
    const response = await apiClient.get<Challenge>(`/api/challenges/${id}`);
    return response;
  } catch (error) {
    console.error(`Failed to fetch challenge ${id}:`, error);
    throw error;
  }
}

/** Admin-only view that includes hint text and storage metadata. */
export async function getAdminChallenge(id: string): Promise<Challenge> {
  return apiClient.get<Challenge>(`/api/challenges/admin/${id}`);
}
export interface ChallengeLesson {
  lessonId: number;
  lessonTitle: string;
  lessonTitleDe: string | null;
  moduleId: number;
  moduleTitle: string;
  moduleTitleDe: string | null;
  courseId: number;
  courseSlug: string;
  courseTitle: string;
  courseTitleDe: string | null;
}

/** Lessons of published courses that reference this challenge. */
export async function getChallengeLessons(
  challengeId: string,
): Promise<ChallengeLesson[]> {
  try {
    return await apiClient.get<ChallengeLesson[]>(
      `/api/challenges/${challengeId}/lessons`,
    );
  } catch (error) {
    console.error(`Failed to fetch lessons for challenge ${challengeId}:`, error);
    throw error;
  }
}

export async function getChallengesByCategory(
  category: string,
): Promise<Challenge[]> {
  const allChallenges = await getAllChallenges();
  return allChallenges.filter(
    (challenge) =>
      challenge.category.toLowerCase().includes(category.toLowerCase()) ||
      category.toLowerCase().includes(challenge.category.toLowerCase()),
  );
}

export async function createChallenge(
  challengeData: CreateChallengeData,
): Promise<Challenge> {
  try {
    const formData = new FormData();

    // Append basic fields
    formData.append("title", challengeData.title);
    if (challengeData.titleDe) formData.append("titleDe", challengeData.titleDe);
    formData.append("description", challengeData.description);
    if (challengeData.descriptionDe) formData.append("descriptionDe", challengeData.descriptionDe);
    formData.append("category", challengeData.category);
    formData.append("difficulty", challengeData.difficulty);
    formData.append("points", challengeData.points.toString());
    if (challengeData.flag) formData.append("flag", challengeData.flag);
    if (challengeData.file) formData.append("downloadFile", challengeData.file);

    // Append instance fields if provided
    if (challengeData.dockerImageName) {
      formData.append("dockerImageName", challengeData.dockerImageName);
    }
    if (challengeData.requiresInstance !== undefined) {
      formData.append(
        "requiresInstance",
        challengeData.requiresInstance.toString(),
      );
    }

    return await apiClient.request<Challenge>("/api/challenges", {
      method: "POST",
      body: formData,
    });
  } catch (error) {
    console.error("Failed to create challenge:", error);
    throw error;
  }
}

export async function updateChallenge(
  id: string,
  challengeData: Partial<CreateChallengeData>,
): Promise<Challenge> {
  try {
    const formData = new FormData();

    // Append only provided fields
    if (challengeData.title) formData.append("title", challengeData.title);
    if (challengeData.titleDe) formData.append("titleDe", challengeData.titleDe);
    if (challengeData.description)
      formData.append("description", challengeData.description);
    if (challengeData.descriptionDe)
      formData.append("descriptionDe", challengeData.descriptionDe);
    if (challengeData.category)
      formData.append("category", challengeData.category);
    if (challengeData.difficulty)
      formData.append("difficulty", challengeData.difficulty);
    if (challengeData.points)
      formData.append("points", challengeData.points.toString());
    if (challengeData.flag) formData.append("flag", challengeData.flag);
    if (challengeData.file) formData.append("downloadFile", challengeData.file);
    if (challengeData.dockerImageName)
      formData.append("dockerImageName", challengeData.dockerImageName);
    if (challengeData.requiresInstance !== undefined) {
      formData.append(
        "requiresInstance",
        challengeData.requiresInstance.toString(),
      );
    }
    if (challengeData.hints && challengeData.hints.length > 0) {
      challengeData.hints.forEach((hint) => formData.append("hints", hint));
    }

    return await apiClient.request<Challenge>(`/api/challenges/${id}`, {
      method: "PUT",
      body: formData,
    });
  } catch (error) {
    console.error("Failed to update challenge:", error);
    throw error;
  }
}

export async function deleteChallenge(id: string): Promise<void> {
  try {
    await apiClient.request<void>(`/api/challenges/${id}`, {
      method: "DELETE",
    });
  } catch (error) {
    console.error("Failed to delete challenge:", error);
    if (error instanceof Error && error.message.includes("404")) {
      throw new Error("Challenge not found. It may have already been deleted.");
    }
    if (error instanceof Error) {
      throw error;
    }
    throw new Error("Failed to delete challenge. Please try again.");
  }
}

export async function downloadChallengeFile(id: string): Promise<Blob> {
  try {
    const { blob } = await apiClient.requestBlob(
      `/api/challenges/${id}/download`,
      {
        method: "GET",
      },
    );

    return blob;
  } catch (error) {
    console.error("Failed to download challenge file:", error);
    throw error;
  }
}
